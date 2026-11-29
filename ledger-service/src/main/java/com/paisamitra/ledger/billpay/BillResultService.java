package com.paisamitra.ledger.billpay;

import com.paisamitra.common.events.BillerResultMessage;
import com.paisamitra.ledger.account.Account;
import com.paisamitra.ledger.account.AccountService;
import com.paisamitra.ledger.account.AccountType;
import com.paisamitra.ledger.journal.PostingService;
import com.paisamitra.ledger.journal.PostingService.Leg;
import com.paisamitra.ledger.txn.RetryingTransactionExecutor;
import com.paisamitra.ledger.txn.Transaction;
import com.paisamitra.ledger.txn.TransactionRepository;
import com.paisamitra.ledger.txn.TxnState;
import com.paisamitra.ledger.txn.TxnStateMachine;
import com.paisamitra.ledger.txn.TxnType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Applies a biller result to the ledger, IDEMPOTENTLY: results can arrive twice (at-least-once delivery) or as
 * UNKNOWN followed by SUCCESS/FAILED. The state check makes a repeat a no-op, so money is settled or refunded
 * exactly once.
 * <ul>
 *   <li>SUCCESS: Dr BILLER_SUSPENSE / Cr BILLER_PAYABLE(biller), plus commission Dr COMMISSION_EXPENSE /
 *       Cr AGENT_COMMISSION_PAYABLE(agent) → COMPLETED</li>
 *   <li>FAILED: → FAILED, then Dr BILLER_SUSPENSE / Cr AGENT_FLOAT (refund) → REVERSED</li>
 *   <li>UNKNOWN: → UNKNOWN, no money moves (it stays safely in suspense)</li>
 * </ul>
 */
@Service
public class BillResultService {

    private static final Logger log = LoggerFactory.getLogger(BillResultService.class);
    private static final Set<TxnState> AWAITING_OUTCOME = EnumSet.of(TxnState.FUNDS_BLOCKED, TxnState.SENT_TO_BILLER,
            TxnState.UNKNOWN);

    private final RetryingTransactionExecutor executor;
    private final TransactionRepository transactions;
    private final AccountService accounts;
    private final PostingService posting;
    private final TxnStateMachine stateMachine;
    private final CommissionRule.Rules commissions;

    public BillResultService(RetryingTransactionExecutor executor, TransactionRepository transactions,
                             AccountService accounts, PostingService posting, TxnStateMachine stateMachine,
                             CommissionRule.Rules commissions) {
        this.executor = executor;
        this.transactions = transactions;
        this.accounts = accounts;
        this.posting = posting;
        this.stateMachine = stateMachine;
        this.commissions = commissions;
    }

    /** One BILLER_PAYABLE account per biller, so settlement (Phase 6) pays each biller exactly what we owe it. */
    public static UUID billerOwnerId(String billerCode) {
        return UUID.nameUUIDFromBytes(("biller:" + billerCode).getBytes(StandardCharsets.UTF_8));
    }

    public void apply(BillerResultMessage result) {
        executor.execute(() -> {
            Transaction txn = transactions.findById(result.txnId())
                    .filter(t -> t.getType() == TxnType.BILL_PAY).orElse(null);
            if (txn == null) {
                log.warn("Result for unknown bill payment {} ({}): ignored", result.reference(), result.txnId());
                return null;
            }
            if (!AWAITING_OUTCOME.contains(txn.getState())) {
                log.info("Result {} for {} ignored: already {}", result.status(), txn.getReference(), txn.getState());
                return null;
            }
            switch (result.status()) {
                case UNKNOWN -> {
                    if (txn.getState() != TxnState.UNKNOWN) {
                        stateMachine.transition(txn, TxnState.UNKNOWN, "biller outcome unknown: " + result.failureReason());
                    }
                }
                case SUCCESS -> settle(txn, result);
                case FAILED -> refund(txn, result);
            }
            return null;
        });
    }

    private void settle(Transaction txn, BillerResultMessage result) {
        long amount = txn.getAmountPaise();
        Account suspense = accounts.system(AccountType.BILLER_SUSPENSE);
        Account payable = accounts.getOrOpen(AccountType.BILLER_PAYABLE, billerOwnerId(txn.getBillerCode()));
        posting.post(txn.getId(), "Bill pay settled " + txn.getReference(), List.of(
                new Leg(suspense, +amount),
                new Leg(payable, -amount)));

        long commission = commissions.commissionPaise(txn.getBillerType(), amount);
        if (commission > 0) {
            Account expense = accounts.system(AccountType.COMMISSION_EXPENSE);
            Account agentCommission = accounts.getOrOpen(AccountType.AGENT_COMMISSION_PAYABLE, txn.getAgentId());
            posting.post(txn.getId(), "Agent commission " + txn.getReference(), List.of(
                    new Leg(expense, +commission),
                    new Leg(agentCommission, -commission)));
        }
        stateMachine.transition(txn, TxnState.COMPLETED, "biller confirmed (ref " + result.billerTxnId() + ")");
    }

    private void refund(Transaction txn, BillerResultMessage result) {
        stateMachine.transition(txn, TxnState.FAILED, "biller: " + result.failureReason());
        Account suspense = accounts.system(AccountType.BILLER_SUSPENSE);
        Account agentFloat = accounts.getOrOpen(AccountType.AGENT_FLOAT, txn.getAgentId());
        posting.post(txn.getId(), "Bill pay reversed " + txn.getReference(), List.of(
                new Leg(suspense, +txn.getAmountPaise()),
                new Leg(agentFloat, -txn.getAmountPaise())));
        stateMachine.transition(txn, TxnState.REVERSED, "funds returned to agent float");
    }
}
