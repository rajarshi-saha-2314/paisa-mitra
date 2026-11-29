package com.paisamitra.ledger.txn;

import com.paisamitra.common.error.ErrorCode;
import com.paisamitra.common.error.PaisaMitraException;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.EnumMap;
import java.util.Map;
import java.util.Set;

import static com.paisamitra.ledger.txn.TxnState.AWAITING_OTP;
import static com.paisamitra.ledger.txn.TxnState.COMPLETED;
import static com.paisamitra.ledger.txn.TxnState.FAILED;
import static com.paisamitra.ledger.txn.TxnState.INITIATED;

/**
 * The single gatekeeper for transaction states: only listed transitions are legal, and every transition is
 * written to txn_state_history. Bill-pay states join in Phase 4.
 */
@Component
public class TxnStateMachine {

    private static final Map<TxnType, Map<TxnState, Set<TxnState>>> ALLOWED = new EnumMap<>(Map.of(
            TxnType.FLOAT_TOPUP, Map.of(INITIATED, Set.of(COMPLETED)),
            TxnType.CASH_IN, Map.of(INITIATED, Set.of(COMPLETED)),
            TxnType.CASH_OUT, Map.of(
                    INITIATED, Set.of(AWAITING_OTP, FAILED),
                    AWAITING_OTP, Set.of(COMPLETED, FAILED))));

    private final TxnStateHistoryRepository history;
    private final Clock clock;

    public TxnStateMachine(TxnStateHistoryRepository history, Clock clock) {
        this.history = history;
        this.clock = clock;
    }

    public static boolean isAllowed(TxnType type, TxnState from, TxnState to) {
        return ALLOWED.getOrDefault(type, Map.of()).getOrDefault(from, Set.of()).contains(to);
    }

    /** Records the initial INITIATED state of a newly created transaction. */
    public void recordCreated(Transaction txn) {
        history.save(new TxnStateHistory(txn.getId(), null, txn.getState(), "created", clock.instant()));
    }

    public void transition(Transaction txn, TxnState to, String reason) {
        TxnState from = txn.getState();
        if (!isAllowed(txn.getType(), from, to)) {
            throw new PaisaMitraException(ErrorCode.TXN_INVALID_STATE,
                    "Transaction " + txn.getReference() + " is " + from + " and can't move to " + to);
        }
        txn.moveTo(to, clock.instant());
        history.save(new TxnStateHistory(txn.getId(), from, to, reason, clock.instant()));
    }
}
