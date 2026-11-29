package com.paisamitra.ledger.txn;

import com.paisamitra.common.error.ErrorCode;
import com.paisamitra.common.error.PaisaMitraException;
import com.paisamitra.ledger.config.LedgerProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;

/**
 * Runs money-moving work in a transaction and retries it when it loses a concurrency race.
 *
 * <p>Retrying the WHOLE transaction (not just the final UPDATE) is the point: each attempt re-reads the
 * current balance and re-runs the overdraft and limit checks, so a retry can never act on stale data.
 * The random 10-50 ms backoff spreads out competing retries so they don't collide again in lockstep.
 * Business errors (e.g. INSUFFICIENT_FLOAT) are not retried: they would just fail again.
 */
@Component
public class RetryingTransactionExecutor {

    private static final Logger log = LoggerFactory.getLogger(RetryingTransactionExecutor.class);

    private final TransactionTemplate transaction;
    private final int maxAttempts;

    public RetryingTransactionExecutor(TransactionTemplate transaction, LedgerProperties props) {
        this.transaction = transaction;
        this.maxAttempts = props.optimisticLock().maxAttempts();
    }

    public <T> T execute(Supplier<T> work) {
        for (int attempt = 1; ; attempt++) {
            try {
                return transaction.execute(status -> work.get());
            } catch (ConcurrencyFailureException e) {   // optimistic-lock conflict (or a deadlock victim)
                if (attempt >= maxAttempts) {
                    log.info("Giving up after {} concurrent-update conflicts", attempt);
                    throw new PaisaMitraException(ErrorCode.CONCURRENT_UPDATE,
                            "Too many simultaneous updates. Please retry with the same Idempotency-Key.");
                }
                backoff();
            }
        }
    }

    private static void backoff() {
        try {
            Thread.sleep(ThreadLocalRandom.current().nextLong(10, 51));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new PaisaMitraException(ErrorCode.CONCURRENT_UPDATE, "Interrupted while retrying");
        }
    }
}
