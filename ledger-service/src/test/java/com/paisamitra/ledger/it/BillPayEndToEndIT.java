package com.paisamitra.ledger.it;

import com.paisamitra.common.events.BillerDispatchMessage;
import com.paisamitra.common.events.BillerResultMessage;
import com.paisamitra.common.events.BillerResultMessage.Status;
import com.paisamitra.common.events.JmsQueues;
import com.paisamitra.common.security.Role;
import com.paisamitra.ledger.billpay.BillResultService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jms.core.JmsTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The ledger side of bill pay over a REAL broker: block funds + outbox in one transaction, the relay publishes
 * to biller.dispatch, and results on biller.result settle, refund or wait, exactly once.
 * (This test plays biller-service: it reads dispatches and sends results.)
 */
class BillPayEndToEndIT extends AbstractLedgerIT {

    private static final long FLOAT = 1_000_000;      // Rs 10,000
    private static final long BILL = 199_900;         // Rs 1,999 electricity bill
    private static final long COMMISSION = 999;       // 0.5%, rounded down

    @Autowired JmsTemplate jms;

    private UUID agent;

    @BeforeEach
    void fundAgent() {
        agent = UUID.randomUUID();
        topUps.topUp(OPS_USER, agent, FLOAT);
    }

    private String payBill(String billerCode, String accountRef, long amount) throws Exception {
        return json(postMoney("/api/v1/ledger/bill-payments",
                "{\"billerCode\":\"%s\",\"accountRef\":\"%s\",\"amountPaise\":%d}".formatted(billerCode, accountRef, amount),
                agent, Role.AGENT, UUID.randomUUID().toString())
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.state").value("FUNDS_BLOCKED")), "$.reference");
    }

    /** What biller-service would receive: the relay must publish it (we skip other tests' messages). */
    private BillerDispatchMessage awaitDispatch(String reference) {
        jms.setReceiveTimeout(500);
        long deadline = System.currentTimeMillis() + 10_000;
        while (System.currentTimeMillis() < deadline) {
            Object o = jms.receiveAndConvert(JmsQueues.BILLER_DISPATCH);
            if (o instanceof BillerDispatchMessage m && m.reference().equals(reference)) {
                return m;
            }
        }
        throw new AssertionError("No dispatch for " + reference);
    }

    private void sendResult(BillerDispatchMessage d, Status status, String reason) {
        jms.convertAndSend(JmsQueues.BILLER_RESULT,
                new BillerResultMessage(d.txnId(), d.reference(), status, status == Status.SUCCESS ? "B-1" : null,
                        reason, Instant.now()));
    }

    private String state(String reference) {
        return jdbc.queryForObject("select state from transactions where reference = ?", String.class, reference);
    }

    private void awaitState(String reference, String expected) throws InterruptedException {
        long deadline = System.currentTimeMillis() + Duration.ofSeconds(10).toMillis();
        while (System.currentTimeMillis() < deadline) {
            if (expected.equals(state(reference))) {
                return;
            }
            Thread.sleep(100);
        }
        assertThat(state(reference)).isEqualTo(expected);
    }

    private long balance(String type, UUID owner) {
        Long v = jdbc.query("select balance_paise * normal_sign from accounts where account_type = ? and owner_id = ?",
                rs -> rs.next() ? rs.getLong(1) : 0L, type, owner);
        return v == null ? 0 : v;
    }

    private long journalsFor(String reference) {
        return jdbc.queryForObject("""
                select count(*) from journals j join transactions t on t.id = j.txn_id where t.reference = ?""",
                Long.class, reference);
    }

    @Test
    void successSettlesToTheBillersPayableAndAccruesCommissionExactlyOnce() throws Exception {
        UUID bses = BillResultService.billerOwnerId("BSES_DELHI");
        long payableBefore = balance("BILLER_PAYABLE", bses);

        String ref = payBill("BSES_DELHI", "1234567890", BILL);
        assertThat(floatOf(agent)).isEqualTo(FLOAT - BILL);              // blocked immediately

        BillerDispatchMessage dispatch = awaitDispatch(ref);              // relayed from the outbox
        assertThat(dispatch.amountPaise()).isEqualTo(BILL);
        assertThat(dispatch.accountRef()).isEqualTo("1234567890");
        awaitState(ref, "SENT_TO_BILLER");

        sendResult(dispatch, Status.SUCCESS, null);
        awaitState(ref, "COMPLETED");
        sendResult(dispatch, Status.SUCCESS, null);                      // duplicate delivery
        Thread.sleep(500);

        assertThat(balance("BILLER_PAYABLE", bses) - payableBefore).isEqualTo(BILL);
        assertThat(balance("AGENT_COMMISSION_PAYABLE", agent)).isEqualTo(COMMISSION);
        assertThat(floatOf(agent)).isEqualTo(FLOAT - BILL);
        assertThat(journalsFor(ref)).as("block + settle + commission, no duplicates").isEqualTo(3);
        assertThat(jdbc.queryForObject("select coalesce(sum(amount_paise),0) from journal_entries", Long.class)).isZero();
    }

    @Test
    void failureRefundsTheAgentAndEndsReversed() throws Exception {
        String ref = payBill("BSES_DELHI", "1234567890", BILL);
        BillerDispatchMessage dispatch = awaitDispatch(ref);

        sendResult(dispatch, Status.FAILED, "Consumer account rejected by biller");
        awaitState(ref, "REVERSED");

        assertThat(floatOf(agent)).isEqualTo(FLOAT);                     // every paisa back
        assertThat(balance("AGENT_COMMISSION_PAYABLE", agent)).isZero();
        List<String> states = jdbc.queryForList("""
                select h.to_state from txn_state_history h join transactions t on t.id = h.txn_id
                where t.reference = ? order by h.created_at""", String.class, ref);
        assertThat(states).containsSubsequence("INITIATED", "FUNDS_BLOCKED", "FAILED", "REVERSED");
    }

    @Test
    void unknownKeepsMoneyInSuspenseUntilTheFinalResult() throws Exception {
        String ref = payBill("TATA_PLAY", "1234567890", 19_900);
        BillerDispatchMessage dispatch = awaitDispatch(ref);

        sendResult(dispatch, Status.UNKNOWN, "No response from biller");
        awaitState(ref, "UNKNOWN");
        assertThat(floatOf(agent)).isEqualTo(FLOAT - 19_900);           // still blocked, neither paid nor refunded

        sendResult(dispatch, Status.SUCCESS, null);                      // poller resolved it
        awaitState(ref, "COMPLETED");
        assertThat(balance("AGENT_COMMISSION_PAYABLE", agent)).isEqualTo(500);   // DTH flat Rs 5
    }

    @Test
    void invalidAccountOrInsufficientFloatBlocksNothing() throws Exception {
        postMoney("/api/v1/ledger/bill-payments",
                "{\"billerCode\":\"BSES_DELHI\",\"accountRef\":\"123\",\"amountPaise\":1000}", agent, Role.AGENT,
                UUID.randomUUID().toString())
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("INVALID_ACCOUNT_REF"));
        postMoney("/api/v1/ledger/bill-payments",
                "{\"billerCode\":\"BSES_DELHI\",\"accountRef\":\"1234567890\",\"amountPaise\":2000000}", agent,
                Role.AGENT, UUID.randomUUID().toString())
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("INSUFFICIENT_FLOAT"));
        postMoney("/api/v1/ledger/bill-payments",
                "{\"billerCode\":\"NOPE\",\"accountRef\":\"1234567890\",\"amountPaise\":1000}", agent, Role.AGENT,
                UUID.randomUUID().toString())
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("BILLER_NOT_FOUND"));

        assertThat(floatOf(agent)).isEqualTo(FLOAT);
        assertThat(jdbc.queryForObject("select count(*) from transactions where agent_id = ? and type = 'BILL_PAY'",
                Long.class, agent)).isZero();
        assertThat(jdbc.queryForObject("""
                select count(*) from outbox o join transactions t on t.id = o.aggregate_id
                where t.agent_id = ? and t.type = 'BILL_PAY'""",
                Long.class, agent)).isZero();
    }
}
