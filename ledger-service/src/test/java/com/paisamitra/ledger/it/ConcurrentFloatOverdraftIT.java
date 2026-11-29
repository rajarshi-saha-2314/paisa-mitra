package com.paisamitra.ledger.it;

import com.paisamitra.common.error.ErrorCode;
import com.paisamitra.common.error.PaisaMitraException;
import com.paisamitra.ledger.txn.TxnDtos.TxnResponse;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Resume claim R3: optimistic locking prevents overdrafts. Many requests race for the same balance at the same
 * instant (released together by a latch); at most what the balance covers may succeed, and it never goes negative.
 */
class ConcurrentFloatOverdraftIT extends AbstractLedgerIT {

    @Test
    void parallelCashInsCannotOverdrawAnAgentsFloat() throws Exception {
        UUID agent = UUID.randomUUID();
        topUps.topUp(OPS_USER, agent, 1_000_000);   // Rs 10,000 float

        CountDownLatch start = new CountDownLatch(1);
        List<Callable<String>> calls = new ArrayList<>();
        for (int i = 0; i < 20; i++) {   // 20 x Rs 1,000 = Rs 20,000 demanded from a Rs 10,000 float
            UUID customer = UUID.randomUUID();
            calls.add(() -> {
                start.await();
                try {
                    cashIns.cashIn(agent, customer, 100_000);
                    return "OK";
                } catch (PaisaMitraException e) {
                    return e.code().name();
                }
            });
        }
        List<String> results = runTogether(calls, start);

        long successes = results.stream().filter("OK"::equals).count();
        assertThat(successes).isBetween(1L, 10L);
        assertThat(results).filteredOn(r -> !r.equals("OK"))
                .allMatch(r -> r.equals(ErrorCode.INSUFFICIENT_FLOAT.name()) || r.equals(ErrorCode.CONCURRENT_UPDATE.name()));
        assertThat(floatOf(agent)).isGreaterThanOrEqualTo(0).isEqualTo(1_000_000 - successes * 100_000);
    }

    @Test
    void parallelCashOutConfirmsCannotOverdrawACustomersWallet() throws Exception {
        UUID agent = UUID.randomUUID();
        UUID customer = UUID.randomUUID();
        topUps.topUp(OPS_USER, agent, 1_000_000);
        cashIns.cashIn(agent, customer, 500_000);   // wallet Rs 5,000

        // 4 cash-outs of Rs 2,000 each (Rs 8,000 > Rs 5,000), all past the initiate-time balance check.
        List<TxnResponse> pending = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            pending.add(cashOuts.initiate(agent, customer, 200_000));
        }
        CountDownLatch start = new CountDownLatch(1);
        List<Callable<String>> calls = new ArrayList<>();
        for (TxnResponse txn : pending) {
            calls.add(() -> {
                start.await();
                try {
                    cashOuts.confirm(agent, txn.reference(), identity.otpFor(customer, txn.reference()));
                    return "OK";
                } catch (PaisaMitraException e) {
                    return e.code().name();
                }
            });
        }
        List<String> results = runTogether(calls, start);

        long successes = results.stream().filter("OK"::equals).count();
        assertThat(successes).isBetween(1L, 2L);   // Rs 5,000 covers at most two Rs 2,000 withdrawals
        assertThat(walletOf(customer)).isGreaterThanOrEqualTo(0).isEqualTo(500_000 - successes * 200_000);
    }

    private static List<String> runTogether(List<Callable<String>> calls, CountDownLatch start) throws Exception {
        List<String> results = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(calls.size())) {
            var futures = calls.stream().map(pool::submit).toList();
            start.countDown();   // release every thread at the same moment
            for (var f : futures) {
                results.add(f.get());
            }
        }
        return results;
    }
}
