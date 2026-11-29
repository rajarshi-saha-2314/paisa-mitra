package com.paisamitra.ledger.txn;

import com.paisamitra.common.error.ErrorCode;
import com.paisamitra.common.error.PaisaMitraException;
import com.paisamitra.ledger.account.Account;
import com.paisamitra.ledger.account.AccountService;
import com.paisamitra.ledger.account.AccountType;
import com.paisamitra.ledger.client.IdentityClient;
import com.paisamitra.ledger.client.IdentityClient.CustomerKyc;
import com.paisamitra.ledger.config.ClockConfig;
import com.paisamitra.ledger.journal.PostingService;
import com.paisamitra.ledger.journal.PostingService.Leg;
import com.paisamitra.ledger.limits.LimitPolicies;
import com.paisamitra.ledger.limits.LimitPolicy;
import com.paisamitra.ledger.txn.TxnDtos.TxnResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * OTP-consented cash withdrawal, in two steps:
 * <ol>
 *   <li>{@link #initiate}: checks KYC/limits/balance, creates the txn (AWAITING_OTP), asks identity to SMS the
 *       customer an OTP bound to THIS reference and amount.</li>
 *   <li>{@link #confirm}: the agent types the OTP the customer reads out. identity verifies it, then we post
 *       Dr CUSTOMER_WALLET (balance down) / Cr AGENT_FLOAT (agent's balance up; they handed over cash).</li>
 * </ol>
 * The balance and limits are re-checked at confirm under optimistic locking: that check is authoritative.
 */
@Service
public class CashOutService {

    /** OTP errors after which this transaction can never complete: mark it FAILED. */
    private static final Set<ErrorCode> TERMINAL_OTP_ERRORS = Set.of(ErrorCode.OTP_ATTEMPTS_EXCEEDED,
            ErrorCode.OTP_EXPIRED, ErrorCode.OTP_NOT_FOUND);

    private final IdentityClient identity;
    private final LimitPolicies limits;
    private final RetryingTransactionExecutor executor;
    private final TransactionTemplate transaction;
    private final AccountService accounts;
    private final PostingService posting;
    private final TxnFactory txnFactory;
    private final TxnStateMachine stateMachine;
    private final TransactionRepository transactions;
    private final Clock clock;

    public CashOutService(IdentityClient identity, LimitPolicies limits, RetryingTransactionExecutor executor,
                          TransactionTemplate transaction, AccountService accounts, PostingService posting,
                          TxnFactory txnFactory, TxnStateMachine stateMachine, TransactionRepository transactions,
                          Clock clock) {
        this.identity = identity;
        this.limits = limits;
        this.executor = executor;
        this.transaction = transaction;
        this.accounts = accounts;
        this.posting = posting;
        this.txnFactory = txnFactory;
        this.stateMachine = stateMachine;
        this.transactions = transactions;
        this.clock = clock;
    }

    public TxnResponse initiate(UUID agentId, UUID customerId, long amountPaise) {
        CustomerKyc kyc = CashInService.activeCustomer(identity, customerId);
        LimitPolicy policy = limits.forTier(kyc.kycTier());
        policy.checkCashOut(amountPaise, cashedOutToday(customerId));   // MIN_KYC: CASH_OUT_REQUIRES_FULL_KYC
        long balance = accounts.displayBalance(AccountType.CUSTOMER_WALLET, customerId);
        if (balance < amountPaise) {   // early feedback; the authoritative check is at confirm
            throw new PaisaMitraException(ErrorCode.INSUFFICIENT_BALANCE, "Customer wallet has insufficient balance",
                    java.util.Map.of("availablePaise", balance));
        }

        Transaction txn = transaction.execute(status -> {
            Transaction t = txnFactory.create(TxnType.CASH_OUT, agentId, customerId, amountPaise, agentId);
            stateMachine.transition(t, TxnState.AWAITING_OTP, "OTP requested");
            return t;
        });

        try {
            identity.sendCashOutOtp(customerId, txn.getReference(), amountPaise, agentId);
        } catch (PaisaMitraException e) {
            markFailed(txn.getId(), "OTP not sent: " + e.code());
            throw e;
        }
        return TxnResponse.of(txn);
    }

    public TxnResponse confirm(UUID agentId, String reference, String otp) {
        Transaction txn = transactions.findByReference(reference)
                .filter(t -> t.getType() == TxnType.CASH_OUT)
                .orElseThrow(() -> new PaisaMitraException(ErrorCode.TXN_NOT_FOUND, "Transaction not found"));
        if (!txn.getAgentId().equals(agentId)) {
            throw new PaisaMitraException(ErrorCode.ACCESS_DENIED, "Only the agent who started this cash-out can confirm it");
        }
        if (txn.getState() != TxnState.AWAITING_OTP) {
            throw new PaisaMitraException(ErrorCode.TXN_INVALID_STATE, "Transaction is " + txn.getState());
        }

        try {
            identity.verifyCashOutOtp(txn.getCustomerId(), reference, txn.getAmountPaise(), otp);
        } catch (PaisaMitraException e) {
            if (TERMINAL_OTP_ERRORS.contains(e.code())) {
                markFailed(txn.getId(), "OTP " + e.code());
            }
            throw e;   // OTP_INVALID: stays AWAITING_OTP so the agent can re-enter it
        }

        CustomerKyc kyc = CashInService.activeCustomer(identity, txn.getCustomerId());
        LimitPolicy policy = limits.forTier(kyc.kycTier());
        try {
            return executor.execute(() -> {
                Transaction fresh = transactions.findById(txn.getId()).orElseThrow();
                if (fresh.getState() != TxnState.AWAITING_OTP) {
                    throw new PaisaMitraException(ErrorCode.TXN_INVALID_STATE, "Transaction is " + fresh.getState());
                }
                policy.checkCashOut(fresh.getAmountPaise(), cashedOutToday(fresh.getCustomerId()));
                Account wallet = accounts.getOrOpen(AccountType.CUSTOMER_WALLET, fresh.getCustomerId());
                Account agentFloat = accounts.getOrOpen(AccountType.AGENT_FLOAT, fresh.getAgentId());
                posting.post(fresh.getId(), "Cash-out " + reference, List.of(
                        new Leg(wallet, +fresh.getAmountPaise()),     // throws INSUFFICIENT_BALANCE if wallet can't cover
                        new Leg(agentFloat, -fresh.getAmountPaise())));
                stateMachine.transition(fresh, TxnState.COMPLETED, "OTP verified, posted");
                return TxnResponse.of(fresh);
            });
        } catch (PaisaMitraException e) {
            if (e.code() == ErrorCode.INSUFFICIENT_BALANCE || e.code() == ErrorCode.KYC_LIMIT_EXCEEDED
                    || e.code() == ErrorCode.CASH_OUT_REQUIRES_FULL_KYC) {
                markFailed(txn.getId(), e.code().name());   // the OTP is spent; this txn can't complete
            }
            throw e;
        }
    }

    private void markFailed(UUID txnId, String reason) {
        transaction.executeWithoutResult(status -> transactions.findById(txnId)
                .filter(t -> TxnStateMachine.isAllowed(t.getType(), t.getState(), TxnState.FAILED))
                .ifPresent(t -> stateMachine.transition(t, TxnState.FAILED, reason)));
    }

    private long cashedOutToday(UUID customerId) {
        Instant startOfDay = LocalDate.now(clock.withZone(ClockConfig.BUSINESS_ZONE))
                .atStartOfDay(ClockConfig.BUSINESS_ZONE).toInstant();
        return transactions.sumCompletedCashOutsSince(customerId, startOfDay);
    }
}
