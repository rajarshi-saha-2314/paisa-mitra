package com.paisamitra.ledger.it;

import com.paisamitra.common.error.PaisaMitraException;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Resume claim R2: 1,000 random transactions fired concurrently (top-ups, cash-ins, full OTP cash-outs) across
 * shared agents and customers, so balances race constantly. Afterwards the books must be perfect.
 */
class ZeroSumInvariantIT extends AbstractLedgerIT {

    @Test
    void thousandRandomConcurrentTransactionsKeepTheBooksBalanced() throws Exception {
        List<UUID> agents = new ArrayList<>();
        List<UUID> customers = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            agents.add(UUID.randomUUID());
        }
        for (int i = 0; i < 40; i++) {
            customers.add(UUID.randomUUID());
        }
        agents.forEach(a -> topUps.topUp(OPS_USER, a, 2_000_000));   // Rs 20,000 float each

        Map<String, AtomicInteger> outcomes = new ConcurrentHashMap<>();
        List<Callable<Void>> work = new ArrayList<>();
        for (int i = 0; i < 1_000; i++) {
            work.add(() -> {
                ThreadLocalRandom r = ThreadLocalRandom.current();
                UUID agent = agents.get(r.nextInt(agents.size()));
                UUID customer = customers.get(r.nextInt(customers.size()));
                long amount = (r.nextInt(1, 300)) * 1_000L;   // Rs 10 .. Rs 2,990
                String outcome;
                try {
                    switch (r.nextInt(10)) {
                        case 0 -> topUps.topUp(OPS_USER, agent, amount);
                        case 1, 2, 3, 4, 5 -> cashIns.cashIn(agent, customer, amount);
                        default -> {
                            var txn = cashOuts.initiate(agent, customer, amount);
                            cashOuts.confirm(agent, txn.reference(), identity.otpFor(customer, txn.reference()));
                        }
                    }
                    outcome = "OK";
                } catch (PaisaMitraException e) {
                    outcome = e.code().name();   // expected business rejections (insufficient funds, limits, contention)
                }
                outcomes.computeIfAbsent(outcome, k -> new AtomicInteger()).incrementAndGet();
                return null;
            });
        }
        try (ExecutorService pool = Executors.newFixedThreadPool(16)) {
            for (var f : pool.invokeAll(work)) {
                f.get();   // rethrows any unexpected (non-business) exception
            }
        }
        System.out.println("ZeroSumInvariantIT outcomes: " + outcomes);
        assertThat(outcomes.get("OK").get()).as("most transactions should succeed").isGreaterThan(300);

        // 1. Double entry: all entries in the whole ledger sum to zero...
        assertThat(jdbc.queryForObject("select coalesce(sum(amount_paise), 0) from journal_entries", Long.class))
                .isZero();
        // 2. ...and so does every individual journal.
        assertThat(jdbc.queryForObject("""
                select count(*) from (select journal_id from journal_entries group by journal_id
                                      having sum(amount_paise) <> 0) unbalanced""", Long.class)).isZero();
        // 3. Every cached account balance equals the sum of its entries (no lost or double-applied updates).
        assertThat(jdbc.queryForObject("""
                select count(*) from accounts a
                where a.balance_paise <> (select coalesce(sum(e.amount_paise), 0) from journal_entries e
                                          where e.account_id = a.id)""", Long.class)).isZero();
        // 4. No float or wallet ever ended up negative.
        assertThat(jdbc.queryForObject(
                "select count(*) from accounts where not allow_negative and balance_paise * normal_sign < 0",
                Long.class)).isZero();
        // 5. Cash-in/out/top-up: a COMPLETED transaction has exactly one journal; FAILED/AWAITING ones have none.
        assertThat(jdbc.queryForObject("""
                select count(*) from transactions t
                where t.type <> 'BILL_PAY'
                  and (t.state = 'COMPLETED') <> exists (select 1 from journals j where j.txn_id = t.id)""",
                Long.class)).isZero();
        // 6. Bill pay (other ITs share this DB): pending = funds block only (1 journal), COMPLETED = block + settle
        //    + commission (3), REVERSED = block + refund (2). Anything else means money moved twice or not at all.
        assertThat(jdbc.queryForObject("""
                select count(*) from transactions t
                where t.type = 'BILL_PAY'
                  and (select count(*) from journals j where j.txn_id = t.id) <> case t.state
                        when 'COMPLETED' then 3 when 'REVERSED' then 2 else 1 end""", Long.class)).isZero();
    }
}
