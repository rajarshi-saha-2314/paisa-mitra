package com.paisamitra.ledger.internalapi;

import com.paisamitra.common.dto.Money;
import com.paisamitra.ledger.account.Account;
import com.paisamitra.ledger.account.AccountService;
import com.paisamitra.ledger.account.AccountType;
import com.paisamitra.ledger.billpay.BillResultService;
import com.paisamitra.ledger.config.ClockConfig;
import com.paisamitra.ledger.journal.PostingService;
import com.paisamitra.ledger.journal.PostingService.Leg;
import com.paisamitra.ledger.txn.RetryingTransactionExecutor;
import com.paisamitra.ledger.txn.Transaction;
import com.paisamitra.ledger.txn.TransactionRepository;
import com.paisamitra.ledger.txn.TxnFactory;
import com.paisamitra.ledger.txn.TxnState;
import com.paisamitra.ledger.txn.TxnStateMachine;
import com.paisamitra.ledger.txn.TxnType;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Postings requested by settlement-service's batch jobs. Each carries a business key (external_ref, UNIQUE), so a
 * job that crashes and reruns, or runs twice, gets the ORIGINAL posting back instead of paying twice.
 */
@Service
public class SettlementPostingService {

    /** Who "initiated" batch postings (no human user). */
    static final UUID BATCH_USER = UUID.nameUUIDFromBytes("settlement-service".getBytes());

    private final RetryingTransactionExecutor executor;
    private final TransactionRepository transactions;
    private final AccountService accounts;
    private final PostingService posting;
    private final TxnFactory txnFactory;
    private final TxnStateMachine stateMachine;
    private final JdbcTemplate jdbc;

    public SettlementPostingService(RetryingTransactionExecutor executor, TransactionRepository transactions,
                                    AccountService accounts, PostingService posting, TxnFactory txnFactory,
                                    TxnStateMachine stateMachine, JdbcTemplate jdbc) {
        this.executor = executor;
        this.transactions = transactions;
        this.accounts = accounts;
        this.posting = posting;
        this.txnFactory = txnFactory;
        this.stateMachine = stateMachine;
        this.jdbc = jdbc;
    }

    public record BillPaymentRow(String reference, String accountRef, long amountPaise, java.time.Instant initiatedAt) {
    }

    public record PostingResult(String reference, String externalRef, long amountPaise, TxnState state,
                                boolean replayed) {
        static PostingResult of(Transaction t, boolean replayed) {
            return new PostingResult(t.getReference(), t.getExternalRef(), t.getAmountPaise(), t.getState(), replayed);
        }
    }

    public record CommissionPayable(UUID agentId, long balancePaise) {
    }

    /** Our completed bill payments for a biller on an Indian business day (the reconciliation counterpart). */
    @Transactional(readOnly = true)
    public List<BillPaymentRow> completedBillPayments(String billerCode, LocalDate businessDate) {
        var from = businessDate.atStartOfDay(ClockConfig.BUSINESS_ZONE).toInstant();
        var to = businessDate.plusDays(1).atStartOfDay(ClockConfig.BUSINESS_ZONE).toInstant();
        return transactions.completedBillPayments(billerCode, from, to).stream()
                .map(t -> new BillPaymentRow(t.getReference(), t.getAccountRef(), t.getAmountPaise(), t.getCreatedAt()))
                .toList();
    }

    /** Dr BILLER_PAYABLE(biller) / Cr BANK_SETTLEMENT: we pay the biller what reconciliation confirmed. */
    public PostingResult settle(String billerCode, LocalDate businessDate, long amountPaise) {
        Money.requirePositive(amountPaise, "amountPaise");
        String externalRef = "SETTLE-" + billerCode + "-" + businessDate;
        return idempotent(externalRef, () -> {
            Account payable = accounts.getOrOpen(AccountType.BILLER_PAYABLE, BillResultService.billerOwnerId(billerCode));
            Account bank = accounts.system(AccountType.BANK_SETTLEMENT);
            Transaction txn = txnFactory.createExternal(TxnType.SETTLEMENT, null, amountPaise, billerCode, externalRef,
                    BATCH_USER);
            posting.post(txn.getId(), "Biller settlement " + externalRef, List.of(
                    new Leg(payable, +amountPaise),     // INSUFFICIENT_BALANCE if we'd pay more than we owe
                    new Leg(bank, -amountPaise)));
            stateMachine.transition(txn, TxnState.COMPLETED, "settled to biller bank account");
            return txn;
        });
    }

    /** Agents with accrued commission (AGENT_COMMISSION_PAYABLE balance > 0). */
    @Transactional(readOnly = true)
    public List<CommissionPayable> commissionPayables() {
        return jdbc.query("""
                select owner_id, balance_paise * normal_sign as balance from accounts
                where account_type = 'AGENT_COMMISSION_PAYABLE' and balance_paise * normal_sign > 0
                order by owner_id""", (rs, i) -> new CommissionPayable(rs.getObject(1, UUID.class), rs.getLong(2)));
    }

    /** Dr AGENT_COMMISSION_PAYABLE(agent) / Cr AGENT_FLOAT(agent): commission becomes spendable float. */
    public PostingResult payout(UUID agentId, String period, long amountPaise) {
        Money.requirePositive(amountPaise, "amountPaise");
        String externalRef = "PAYOUT-" + agentId + "-" + period;
        return idempotent(externalRef, () -> {
            Account commission = accounts.getOrOpen(AccountType.AGENT_COMMISSION_PAYABLE, agentId);
            Account agentFloat = accounts.getOrOpen(AccountType.AGENT_FLOAT, agentId);
            Transaction txn = txnFactory.createExternal(TxnType.COMMISSION_PAYOUT, agentId, amountPaise, null,
                    externalRef, BATCH_USER);
            posting.post(txn.getId(), "Commission payout " + externalRef, List.of(
                    new Leg(commission, +amountPaise),  // INSUFFICIENT_BALANCE if more than accrued
                    new Leg(agentFloat, -amountPaise)));
            stateMachine.transition(txn, TxnState.COMPLETED, "commission paid into float");
            return txn;
        });
    }

    /**
     * Already posted under this key → return it (replayed=true). Otherwise post; if a concurrent request posted the
     * same key first, the UNIQUE constraint rejects ours and we return theirs.
     */
    private PostingResult idempotent(String externalRef, Supplier<Transaction> post) {
        var existing = transactions.findByExternalRef(externalRef);
        if (existing.isPresent()) {
            return PostingResult.of(existing.get(), true);
        }
        try {
            return PostingResult.of(executor.execute(post), false);
        } catch (DataIntegrityViolationException raced) {
            return PostingResult.of(transactions.findByExternalRef(externalRef).orElseThrow(() -> raced), true);
        }
    }
}
