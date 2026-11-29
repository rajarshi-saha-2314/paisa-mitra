package com.paisamitra.ledger.it;

import com.paisamitra.common.security.Role;
import com.paisamitra.ledger.limits.KycTier;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** API roles, KYC limits, and the database-level safety nets. */
class LedgerApiIT extends AbstractLedgerIT {

    @Test
    void rolesAreEnforcedBeforeValidation() throws Exception {
        UUID agent = UUID.randomUUID();
        postMoney("/api/v1/ledger/float-topups", "{}", agent, Role.AGENT, "k1").andExpect(status().isForbidden());
        postMoney("/api/v1/ledger/cash-ins", "{}", UUID.randomUUID(), Role.CUSTOMER, "k2").andExpect(status().isForbidden());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/ledger/transactions"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void topUpCashInAndBalancesThroughTheApi() throws Exception {
        UUID agent = UUID.randomUUID();
        UUID customer = UUID.randomUUID();
        postMoney("/api/v1/ledger/float-topups", "{\"agentId\":\"%s\",\"amountPaise\":1000000}".formatted(agent),
                OPS_USER, Role.OPS, UUID.randomUUID().toString()).andExpect(status().isCreated())
                .andExpect(jsonPath("$.reference").value(org.hamcrest.Matchers.startsWith("TXN-")));
        postMoney("/api/v1/ledger/cash-ins", "{\"customerId\":\"%s\",\"amountPaise\":50000}".formatted(customer),
                agent, Role.AGENT, UUID.randomUUID().toString()).andExpect(status().isCreated())
                .andExpect(jsonPath("$.state").value("COMPLETED"));

        getAs("/api/v1/ledger/agents/me/float", agent, Role.AGENT).andExpect(jsonPath("$.balancePaise").value(950000));
        getAs("/api/v1/ledger/customers/me/wallet", customer, Role.CUSTOMER)
                .andExpect(jsonPath("$.balancePaise").value(50000)).andExpect(jsonPath("$.kycTier").value("FULL_KYC"));
        // The agent's history: their float top-up + the cash-in.
        getAs("/api/v1/ledger/transactions", agent, Role.AGENT).andExpect(jsonPath("$.totalItems").value(2));
        // Another agent can't see it.
        String ref = jdbc.queryForObject("select reference from transactions where customer_id = ?", String.class, customer);
        getAs("/api/v1/ledger/transactions/" + ref, UUID.randomUUID(), Role.AGENT).andExpect(status().isNotFound());
    }

    @Test
    void minimumKycWalletIsCappedAtTenThousandRupees() throws Exception {
        UUID agent = UUID.randomUUID();
        UUID customer = UUID.randomUUID();
        topUps.topUp(OPS_USER, agent, 5_000_000);
        identity.setTier(customer, KycTier.MIN_KYC);
        cashIns.cashIn(agent, customer, 900_000);   // Rs 9,000
        postMoney("/api/v1/ledger/cash-ins", "{\"customerId\":\"%s\",\"amountPaise\":200000}".formatted(customer),
                agent, Role.AGENT, UUID.randomUUID().toString())
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("KYC_LIMIT_EXCEEDED"))
                .andExpect(jsonPath("$.limitPaise").value(1000000));
        assertThat(walletOf(customer)).isEqualTo(900_000);
    }

    @Test
    void databaseRejectsUnbalancedJournalsEditsAndOverdrafts() {
        UUID agent = UUID.randomUUID();
        topUps.topUp(OPS_USER, agent, 100_000);
        UUID txnId = jdbc.queryForObject(
                "select id from transactions where agent_id = ? and type = 'FLOAT_TOPUP'", UUID.class, agent);
        UUID accountId = jdbc.queryForObject(
                "select id from accounts where owner_id = ? and account_type = 'AGENT_FLOAT'", UUID.class, agent);

        // Deferred trigger: a one-sided journal fails at COMMIT.
        assertThatThrownBy(() -> jdbc.execute("""
                do $$ declare j uuid := gen_random_uuid(); begin
                  insert into journals (id, txn_id, description) values (j, '%s', 'bad');
                  insert into journal_entries (id, journal_id, account_id, amount_paise) values (gen_random_uuid(), j, '%s', 100);
                  set constraints all immediate;
                end $$""".formatted(txnId, accountId))).hasMessageContaining("unbalanced");

        assertThatThrownBy(() -> jdbc.update("update journal_entries set amount_paise = 1 where account_id = ?", accountId))
                .hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.update("update accounts set balance_paise = 1 where id = ?", accountId))
                .hasMessageContaining("no_overdraft");   // credit-normal float with a debit balance = negative float
    }
}
