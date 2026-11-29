package com.paisamitra.ledger.txn;

import com.paisamitra.ledger.metrics.LedgerMetrics;
import com.paisamitra.common.error.ErrorCode;
import com.paisamitra.common.error.PaisaMitraException;
import com.paisamitra.ledger.events.LedgerEvents;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.EnumMap;
import java.util.Map;
import java.util.Set;

import static com.paisamitra.ledger.txn.TxnState.AWAITING_OTP;
import static com.paisamitra.ledger.txn.TxnState.COMPLETED;
import static com.paisamitra.ledger.txn.TxnState.FAILED;
import static com.paisamitra.ledger.txn.TxnState.FUNDS_BLOCKED;
import static com.paisamitra.ledger.txn.TxnState.INITIATED;
import static com.paisamitra.ledger.txn.TxnState.REVERSED;
import static com.paisamitra.ledger.txn.TxnState.SENT_TO_BILLER;
import static com.paisamitra.ledger.txn.TxnState.UNKNOWN;

/**
 * The single gatekeeper for transaction states: only listed transitions are legal, and every transition is
 * written to txn_state_history.
 */
@Component
public class TxnStateMachine {

    private static final Map<TxnType, Map<TxnState, Set<TxnState>>> ALLOWED = new EnumMap<>(Map.of(
            TxnType.FLOAT_TOPUP, Map.of(INITIATED, Set.of(COMPLETED)),
            TxnType.CASH_IN, Map.of(INITIATED, Set.of(COMPLETED)),
            TxnType.SETTLEMENT, Map.of(INITIATED, Set.of(COMPLETED)),
            TxnType.COMMISSION_PAYOUT, Map.of(INITIATED, Set.of(COMPLETED)),
            TxnType.CASH_OUT, Map.of(
                    INITIATED, Set.of(AWAITING_OTP, FAILED),
                    AWAITING_OTP, Set.of(COMPLETED, FAILED)),
            // A result may overtake the relay's SENT_TO_BILLER update, hence FUNDS_BLOCKED -> outcome directly.
            TxnType.BILL_PAY, Map.of(
                    INITIATED, Set.of(FUNDS_BLOCKED),
                    FUNDS_BLOCKED, Set.of(SENT_TO_BILLER, COMPLETED, FAILED, UNKNOWN),
                    SENT_TO_BILLER, Set.of(COMPLETED, FAILED, UNKNOWN),
                    UNKNOWN, Set.of(COMPLETED, FAILED),
                    FAILED, Set.of(REVERSED))));

    private final TxnStateHistoryRepository history;
    private final LedgerEvents events;
    private final Clock clock;
    private final LedgerMetrics metrics;

    public TxnStateMachine(TxnStateHistoryRepository history, LedgerEvents events, Clock clock, LedgerMetrics metrics) {
        this.history = history;
        this.events = events;
        this.clock = clock;
        this.metrics = metrics;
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
        // Single choke point: every finished transaction announces itself, no service can forget to.
        if (to == COMPLETED || to == REVERSED) {
            events.transactionFinished(txn, to);
        }
        // Count once, at the END state: a bill pay's FAILED is only a step on the way to REVERSED.
        if (ALLOWED.getOrDefault(txn.getType(), Map.of()).getOrDefault(to, Set.of()).isEmpty()) {
            metrics.finished(txn.getType(), to);
        }
    }
}
