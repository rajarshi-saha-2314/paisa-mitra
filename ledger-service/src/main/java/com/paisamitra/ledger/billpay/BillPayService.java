package com.paisamitra.ledger.billpay;

import com.paisamitra.common.events.BillerDispatchMessage;
import com.paisamitra.common.events.JmsQueues;
import com.paisamitra.ledger.account.Account;
import com.paisamitra.ledger.account.AccountService;
import com.paisamitra.ledger.account.AccountType;
import com.paisamitra.ledger.client.BillerClient;
import com.paisamitra.ledger.client.BillerClient.BillerInfo;
import com.paisamitra.ledger.journal.PostingService;
import com.paisamitra.ledger.journal.PostingService.Leg;
import com.paisamitra.ledger.outbox.OutboxService;
import com.paisamitra.ledger.txn.RetryingTransactionExecutor;
import com.paisamitra.ledger.txn.Transaction;
import com.paisamitra.ledger.txn.TxnDtos.TxnResponse;
import com.paisamitra.ledger.txn.TxnFactory;
import com.paisamitra.ledger.txn.TxnState;
import com.paisamitra.ledger.txn.TxnStateMachine;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

/**
 * Starts a bill payment. In ONE database transaction: block the agent's funds (Dr AGENT_FLOAT / Cr BILLER_SUSPENSE),
 * record FUNDS_BLOCKED, and put the dispatch message in the outbox. Either all three happen or none do, so money is
 * never blocked without a message to pay it, and a message never goes out for money that wasn't blocked.
 */
@Service
public class BillPayService {

    private final BillerClient billers;
    private final RetryingTransactionExecutor executor;
    private final AccountService accounts;
    private final PostingService posting;
    private final TxnFactory txnFactory;
    private final TxnStateMachine stateMachine;
    private final OutboxService outbox;
    private final Clock clock;

    public BillPayService(BillerClient billers, RetryingTransactionExecutor executor, AccountService accounts,
                          PostingService posting, TxnFactory txnFactory, TxnStateMachine stateMachine,
                          OutboxService outbox, Clock clock) {
        this.billers = billers;
        this.executor = executor;
        this.accounts = accounts;
        this.posting = posting;
        this.txnFactory = txnFactory;
        this.stateMachine = stateMachine;
        this.outbox = outbox;
        this.clock = clock;
    }

    public TxnResponse initiate(UUID agentId, String billerCode, String accountRef, long amountPaise, UUID customerId) {
        // Remote checks first (no DB transaction open): unknown biller / mistyped consumer number fail fast,
        // before a single paisa is blocked.
        BillerInfo biller = billers.biller(billerCode);
        billers.validateAccount(billerCode, accountRef);

        return executor.execute(() -> {
            Account agentFloat = accounts.getOrOpen(AccountType.AGENT_FLOAT, agentId);
            Account suspense = accounts.system(AccountType.BILLER_SUSPENSE);
            Transaction txn = txnFactory.createBillPay(agentId, customerId, amountPaise, biller.code(), biller.type(),
                    accountRef);
            posting.post(txn.getId(), "Bill pay funds blocked " + txn.getReference(), List.of(
                    new Leg(agentFloat, +amountPaise),     // INSUFFICIENT_FLOAT if the agent can't cover it
                    new Leg(suspense, -amountPaise)));
            stateMachine.transition(txn, TxnState.FUNDS_BLOCKED, "funds blocked in suspense");
            outbox.enqueue(JmsQueues.BILLER_DISPATCH, JmsQueues.TYPE_DISPATCH, txn.getId(),
                    new BillerDispatchMessage(txn.getId(), txn.getReference(), biller.code(), biller.type(), accountRef,
                            amountPaise, agentId, clock.instant()));
            return TxnResponse.of(txn);
        });
    }
}
