package com.paisamitra.mockbiller.chaos;

import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicReference;

/**
 * Runtime-adjustable misbehaviour, read on every request.
 *
 * @param latencyMs       added to every /pay call
 * @param failureRate     0..1: biller REJECTS the payment (definitive FAILED, money not taken)
 * @param unavailableRate 0..1: HTTP 503 before accepting anything (never reached: safe to retry)
 * @param timeoutRate     0..1: biller ACCEPTS the payment but answers after {@code slowResponseMs}, so the caller
 *                        times out without knowing the outcome: the realistic UNKNOWN case
 * @param slowResponseMs  how late a "timeout" response comes
 * @param pendingMs       for timed-out payments, /status says PENDING for this long before revealing SUCCESS
 */
@Component
public class ChaosConfig {

    public record Chaos(long latencyMs, double failureRate, double unavailableRate, double timeoutRate,
                        long slowResponseMs, long pendingMs) {
        public static final Chaos CALM = new Chaos(0, 0, 0, 0, 8_000, 15_000);

        public Chaos {
            for (double rate : new double[]{failureRate, unavailableRate, timeoutRate}) {
                if (rate < 0 || rate > 1) {
                    throw new IllegalArgumentException("rates must be between 0 and 1");
                }
            }
            if (latencyMs < 0 || slowResponseMs < 0 || pendingMs < 0) {
                throw new IllegalArgumentException("durations must be >= 0");
            }
        }
    }

    private final AtomicReference<Chaos> current = new AtomicReference<>(Chaos.CALM);

    public Chaos get() {
        return current.get();
    }

    public void set(Chaos chaos) {
        current.set(chaos);
    }
}
