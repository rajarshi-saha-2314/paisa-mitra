package com.paisamitra.ledger.it;

import com.paisamitra.common.security.Role;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Resume claim R4: the same Idempotency-Key sent 10 times at once moves money exactly once. */
class IdempotencyIT extends AbstractLedgerIT {

    @Test
    void tenConcurrentDuplicatesPostExactlyOnce() throws Exception {
        UUID agent = UUID.randomUUID();
        UUID customer = UUID.randomUUID();
        topUps.topUp(OPS_USER, agent, 1_000_000);
        String key = UUID.randomUUID().toString();
        String body = "{\"customerId\":\"%s\",\"amountPaise\":50000}".formatted(customer);

        CountDownLatch start = new CountDownLatch(1);
        List<Callable<MockHttpServletResponse>> calls = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            calls.add(() -> {
                start.await();
                return postMoney("/api/v1/ledger/cash-ins", body, agent, Role.AGENT, key).andReturn().getResponse();
            });
        }
        List<MockHttpServletResponse> responses = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(10)) {
            var futures = calls.stream().map(pool::submit).toList();
            start.countDown();
            for (var f : futures) {
                responses.add(f.get());
            }
        }

        // Each duplicate either got the (original or replayed) 201, or 409 "still in progress".
        assertThat(responses).allMatch(r -> r.getStatus() == 201 || r.getStatus() == 409);
        assertThat(responses).filteredOn(r -> r.getStatus() == 409)
                .allMatch(r -> "1".equals(r.getHeader("Retry-After")));
        // Money moved exactly once.
        assertThat(walletOf(customer)).isEqualTo(50_000);
        assertThat(jdbc.queryForObject("select count(*) from transactions where customer_id = ?", Long.class, customer))
                .isEqualTo(1);

        // A later retry replays the SAME transaction.
        String reference = jdbc.queryForObject("select reference from transactions where customer_id = ?",
                String.class, customer);
        postMoney("/api/v1/ledger/cash-ins", body, agent, Role.AGENT, key)
                .andExpect(status().isCreated())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.reference").value(reference));
    }

    @Test
    void reusingAKeyForADifferentRequestIsRejected() throws Exception {
        UUID agent = UUID.randomUUID();
        UUID customer = UUID.randomUUID();
        topUps.topUp(OPS_USER, agent, 1_000_000);
        String key = UUID.randomUUID().toString();
        postMoney("/api/v1/ledger/cash-ins", "{\"customerId\":\"%s\",\"amountPaise\":50000}".formatted(customer),
                agent, Role.AGENT, key).andExpect(status().isCreated());
        postMoney("/api/v1/ledger/cash-ins", "{\"customerId\":\"%s\",\"amountPaise\":90000}".formatted(customer),
                agent, Role.AGENT, key)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
        assertThat(walletOf(customer)).isEqualTo(50_000);
    }

    @Test
    void businessRejectionsAreReplayedAndMissingKeysRefused() throws Exception {
        UUID agent = UUID.randomUUID();   // no float at all
        String body = "{\"customerId\":\"%s\",\"amountPaise\":50000}".formatted(UUID.randomUUID());
        String key = UUID.randomUUID().toString();
        postMoney("/api/v1/ledger/cash-ins", body, agent, Role.AGENT, key)
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("INSUFFICIENT_FLOAT"));
        postMoney("/api/v1/ledger/cash-ins", body, agent, Role.AGENT, key)
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_FLOAT"));   // replayed, not re-run

        postMoney("/api/v1/ledger/cash-ins", body, agent, Role.AGENT, null)
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REQUIRED"));
    }
}
