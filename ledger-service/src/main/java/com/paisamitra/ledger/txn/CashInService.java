package com.paisamitra.ledger.txn;

import com.paisamitra.common.error.ErrorCode;
import com.paisamitra.common.error.PaisaMitraException;
import com.paisamitra.ledger.account.Account;
import com.paisamitra.ledger.account.AccountService;
import com.paisamitra.ledger.account.AccountType;
import com.paisamitra.ledger.client.IdentityClient;
import com.paisamitra.ledger.client.IdentityClient.CustomerKyc;
import com.paisamitra.ledger.journal.PostingService;
import com.paisamitra.ledger.journal.PostingService.Leg;
import com.paisamitra.ledger.limits.LimitPolicies;
import com.paisamitra.ledger.limits.LimitPolicy;
import com.paisamitra.ledger.txn.TxnDtos.TxnResponse;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

/**
 * Customer hands the agent cash; the agent's e-float moves to the customer's wallet.
 * Dr AGENT_FLOAT (agent's balance down) / Cr CUSTOMER_WALLET (customer's balance up).
 *
 * <p>Rejected requests (limits, insufficient float) roll back completely: no transaction row, no entries.
 * The 422 response (replayed by the idempotency layer) is the record.
 */
@Service
public class CashInService {

    private final IdentityClient identity;
    private final LimitPolicies limits;
    private final RetryingTransactionExecutor executor;
    private final AccountService accounts;
    private final PostingService posting;
    private final TxnFactory txnFactory;
    private final TxnStateMachine stateMachine;

    public CashInService(IdentityClient identity, LimitPolicies limits, RetryingTransactionExecutor executor,
                         AccountService accounts, PostingService posting, TxnFactory txnFactory,
                         TxnStateMachine stateMachine) {
        this.identity = identity;
        this.limits = limits;
        this.executor = executor;
        this.accounts = accounts;
        this.posting = posting;
        this.txnFactory = txnFactory;
        this.stateMachine = stateMachine;
    }

    public TxnResponse cashIn(UUID agentId, UUID customerId, long amountPaise) {
        // Remote call OUTSIDE the DB transaction: never hold row locks while waiting on the network.
        CustomerKyc kyc = activeCustomer(identity, customerId);
        LimitPolicy policy = limits.forTier(kyc.kycTier());

        return executor.execute(() -> {
            Account agentFloat = accounts.getOrOpen(AccountType.AGENT_FLOAT, agentId);
            Account wallet = accounts.getOrOpen(AccountType.CUSTOMER_WALLET, customerId);
            policy.checkCashIn(wallet.displayBalance(), amountPaise);   // fresh balance on every retry

            Transaction txn = txnFactory.create(TxnType.CASH_IN, agentId, customerId, amountPaise, agentId);
            posting.post(txn.getId(), "Cash-in " + txn.getReference(), List.of(
                    new Leg(agentFloat, +amountPaise),   // throws INSUFFICIENT_FLOAT if the agent can't cover it
                    new Leg(wallet, -amountPaise)));
            stateMachine.transition(txn, TxnState.COMPLETED, "posted");
            return TxnResponse.of(txn);
        });
    }

    static CustomerKyc activeCustomer(IdentityClient identity, UUID customerId) {
        CustomerKyc kyc = identity.customerKyc(customerId);
        if (!kyc.isActive()) {
            throw new PaisaMitraException(ErrorCode.ACCOUNT_SUSPENDED, "Customer account is not active");
        }
        return kyc;
    }
}
