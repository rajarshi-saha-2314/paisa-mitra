package com.paisamitra.mockbiller.engine;

import com.paisamitra.mockbiller.chaos.ChaosConfig;
import com.paisamitra.mockbiller.chaos.ChaosConfig.Chaos;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Shared core of all three fake billers: chaos, outcomes, and IDEMPOTENCY on the caller's reference (a repeated
 * /pay for a reference we've seen returns the original outcome: the money is never taken twice).
 */
@Component
public class BillerEngine {

    public enum Outcome { SUCCESS, FAILED }

    public enum Status { SUCCESS, FAILED, PENDING, NOT_FOUND }

    public record Payment(String type, String reference, String accountRef, long amountPaise, Outcome outcome,
                          String billerTxnId, String reason, Instant createdAt, Instant visibleAt) {
    }

    /** What /pay should do. */
    public sealed interface Decision permits Respond, Unavailable {
    }

    public record Respond(Payment payment, long delayMs) implements Decision {
    }

    public record Unavailable() implements Decision {
    }

    private final Map<String, Payment> payments = new ConcurrentHashMap<>();
    private final ChaosConfig chaosConfig;
    private final Clock clock;

    @org.springframework.beans.factory.annotation.Autowired
    public BillerEngine(ChaosConfig chaosConfig) {
        this(chaosConfig, Clock.systemUTC());
    }

    BillerEngine(ChaosConfig chaosConfig, Clock clock) {
        this.chaosConfig = chaosConfig;
        this.clock = clock;
    }

    public Decision pay(String type, String reference, String accountRef, long amountPaise) {
        Chaos chaos = chaosConfig.get();
        Payment existing = payments.get(key(type, reference));
        if (existing != null) {
            return new Respond(existing, chaos.latencyMs());   // idempotent replay: never charge twice
        }
        ThreadLocalRandom random = ThreadLocalRandom.current();
        if (random.nextDouble() < chaos.unavailableRate()) {
            return new Unavailable();                          // nothing recorded: it never reached us
        }
        Instant now = clock.instant();
        boolean slow = random.nextDouble() < chaos.timeoutRate();
        Outcome outcome = random.nextDouble() < chaos.failureRate() ? Outcome.FAILED : Outcome.SUCCESS;
        Payment payment = new Payment(type, reference, accountRef, amountPaise, outcome,
                outcome == Outcome.SUCCESS ? "MB-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase() : null,
                outcome == Outcome.FAILED ? "Consumer account rejected by biller" : null,
                now, slow ? now.plusMillis(chaos.pendingMs()) : now);
        // putIfAbsent: two concurrent duplicates still produce exactly one payment.
        Payment winner = payments.putIfAbsent(key(type, reference), payment);
        Payment recorded = winner == null ? payment : winner;
        return new Respond(recorded, chaos.latencyMs() + (slow && winner == null ? chaos.slowResponseMs() : 0));
    }

    public Status status(String type, String reference) {
        Payment p = payments.get(key(type, reference));
        if (p == null) {
            return Status.NOT_FOUND;
        }
        if (clock.instant().isBefore(p.visibleAt())) {
            return Status.PENDING;
        }
        return p.outcome() == Outcome.SUCCESS ? Status.SUCCESS : Status.FAILED;
    }

    public Collection<Payment> all() {
        return payments.values();
    }

    private static String key(String type, String reference) {
        return type + "|" + reference;
    }
}
