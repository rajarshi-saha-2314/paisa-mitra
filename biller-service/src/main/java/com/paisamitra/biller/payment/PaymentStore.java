package com.paisamitra.biller.payment;

import com.paisamitra.biller.config.BillerProperties;
import com.paisamitra.common.events.BillerDispatchMessage;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * All biller_payments state changes, each in its own short transaction. The slow biller HTTP call happens
 * BETWEEN these transactions, never inside one, so no DB connection or row lock is held while we wait.
 */
@Service
public class PaymentStore {

    /** What the dispatch listener should do with a (possibly repeated) message. */
    public sealed interface Start permits Proceed, AlreadyFinal, AlreadyUnknown, WasInFlight {
    }

    public record Proceed(UUID paymentId) implements Start {
    }

    public record AlreadyFinal(BillerPayment payment) implements Start {
    }

    public record AlreadyUnknown() implements Start {
    }

    /** A previous attempt was mid-call when its process died: the biller may or may not have the payment. */
    public record WasInFlight(BillerPayment payment) implements Start {
    }

    private final BillerPaymentRepository payments;
    private final JdbcTemplate jdbc;
    private final BillerProperties.Reconciliation config;
    private final Clock clock;

    public PaymentStore(BillerPaymentRepository payments, JdbcTemplate jdbc, BillerProperties props, Clock clock) {
        this.payments = payments;
        this.jdbc = jdbc;
        this.config = props.reconciliation();
        this.clock = clock;
    }

    @Transactional
    public Start begin(BillerDispatchMessage m) {
        payments.insertIfAbsent(UUID.randomUUID(), m.txnId(), m.reference(), m.billerCode(), m.accountRef(),
                m.amountPaise(), PaymentStatus.RETRY_PENDING.name(), clock.instant());
        BillerPayment p = payments.findByTxnIdForUpdate(m.txnId()).orElseThrow();
        return switch (p.getStatus()) {
            case SUCCESS, FAILED -> new AlreadyFinal(p);       // duplicate delivery: just re-announce the result
            case UNKNOWN -> new AlreadyUnknown();              // the poller owns it now
            case PROCESSING -> new WasInFlight(p);             // never blindly re-pay an in-flight request
            case RETRY_PENDING -> {                            // new, or last attempt never reached the biller
                p.startAttempt(clock.instant());
                yield new Proceed(p.getId());
            }
        };
    }

    @Transactional
    public void retryPending(UUID id, String reason) {
        payments.findById(id).ifPresent(p -> p.retryPending(reason, clock.instant()));
    }

    /** Outcomes only apply to non-final payments, so a late or duplicate outcome can't flip SUCCESS to FAILED. */
    @Transactional
    public Optional<BillerPayment> succeed(UUID id, String billerTxnId) {
        return payments.findById(id).filter(p -> !p.getStatus().isFinal()).map(p -> {
            p.succeed(billerTxnId, clock.instant());
            return p;
        });
    }

    @Transactional
    public Optional<BillerPayment> fail(UUID id, String reason) {
        return payments.findById(id).filter(p -> !p.getStatus().isFinal()).map(p -> {
            p.fail(reason, clock.instant());
            return p;
        });
    }

    @Transactional
    public Optional<BillerPayment> markUnknown(UUID id, String reason, boolean stuck) {
        Instant now = clock.instant();
        return payments.findById(id).filter(p -> !p.getStatus().isFinal()).map(p -> {
            p.unknown(reason, stuck ? now : now.plus(config.initialBackoff()), stuck, now);
            return p;
        });
    }

    /** DLQ: the message gave up retrying. If we never even recorded it, record it now (as UNKNOWN + stuck). */
    @Transactional
    public Optional<BillerPayment> markDeadLettered(BillerDispatchMessage m) {
        payments.insertIfAbsent(UUID.randomUUID(), m.txnId(), m.reference(), m.billerCode(), m.accountRef(),
                m.amountPaise(), PaymentStatus.RETRY_PENDING.name(), clock.instant());
        BillerPayment p = payments.findByTxnIdForUpdate(m.txnId()).orElseThrow();
        if (p.getStatus().isFinal()) {
            return Optional.empty();
        }
        p.unknown("Biller unreachable after all retries", clock.instant(), true, clock.instant());
        return Optional.of(p);
    }

    /**
     * Claims up to {@code batchSize} due UNKNOWN payments for polling. FOR UPDATE SKIP LOCKED + pushing
     * next_poll_at forward (a lease) means several biller-service instances never poll the same payment at once.
     */
    @Transactional
    public List<UUID> claimDue() {
        Instant now = clock.instant();
        return jdbc.queryForList("""
                update biller_payments set next_poll_at = ?
                where id in (select id from biller_payments
                             where status = 'UNKNOWN' and next_poll_at <= ?
                             order by next_poll_at limit ? for update skip locked)
                returning id""", UUID.class,
                java.sql.Timestamp.from(now.plus(Duration.ofMinutes(2))), java.sql.Timestamp.from(now),
                config.batchSize());
    }

    /** Still unresolved: back off exponentially (capped) and flag for ops after {@code stuckAfter}. */
    @Transactional
    public void reschedule(UUID id) {
        Instant now = clock.instant();
        payments.findById(id).filter(p -> p.getStatus() == PaymentStatus.UNKNOWN).ifPresent(p -> {
            long factor = 1L << Math.min(p.getPollCount(), 20);
            Duration backoff = config.initialBackoff().multipliedBy(factor);
            if (backoff.compareTo(config.maxBackoff()) > 0) {
                backoff = config.maxBackoff();
            }
            boolean stuck = p.getCreatedAt().plus(config.stuckAfter()).isBefore(now);
            p.reschedule(now.plus(backoff), stuck, now);
        });
    }

    @Transactional(readOnly = true)
    public Optional<BillerPayment> find(UUID id) {
        return payments.findById(id);
    }
}
