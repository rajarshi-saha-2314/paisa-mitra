package com.paisamitra.ledger.txn;

import com.paisamitra.ledger.account.Account;
import com.paisamitra.ledger.account.AccountService;
import com.paisamitra.ledger.account.AccountType;
import com.paisamitra.ledger.journal.PostingService;
import com.paisamitra.ledger.journal.PostingService.Leg;
import com.paisamitra.ledger.txn.TxnDtos.TxnResponse;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

/**
 * OPS records that an agent deposited money into the platform's bank account, funding their e-float.
 * Dr BANK_SETTLEMENT (asset up) / Cr AGENT_FLOAT (liability to the agent up).
 */
@Service
public class FloatTopUpService {

    private final RetryingTransactionExecutor executor;
    private final AccountService accounts;
    private final PostingService posting;
    private final TxnFactory txnFactory;
    private final TxnStateMachine stateMachine;

    public FloatTopUpService(RetryingTransactionExecutor executor, AccountService accounts, PostingService posting,
                             TxnFactory txnFactory, TxnStateMachine stateMachine) {
        this.executor = executor;
        this.accounts = accounts;
        this.posting = posting;
        this.txnFactory = txnFactory;
        this.stateMachine = stateMachine;
    }

    public TxnResponse topUp(UUID opsUserId, UUID agentId, long amountPaise) {
        return executor.execute(() -> {
            Account bank = accounts.system(AccountType.BANK_SETTLEMENT);
            Account agentFloat = accounts.getOrOpen(AccountType.AGENT_FLOAT, agentId);
            Transaction txn = txnFactory.create(TxnType.FLOAT_TOPUP, agentId, null, amountPaise, opsUserId);
            posting.post(txn.getId(), "Float top-up " + txn.getReference(), List.of(
                    new Leg(bank, +amountPaise),
                    new Leg(agentFloat, -amountPaise)));
            stateMachine.transition(txn, TxnState.COMPLETED, "posted");
            return TxnResponse.of(txn);
        });
    }
}
