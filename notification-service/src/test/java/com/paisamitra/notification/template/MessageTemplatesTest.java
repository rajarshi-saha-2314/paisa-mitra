package com.paisamitra.notification.template;

import com.paisamitra.common.events.TxnCompletedEvent;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class MessageTemplatesTest {

    private final MessageTemplates templates = new MessageTemplates();

    private static TxnCompletedEvent event(String type, String outcome, long paise, UUID customer, String biller) {
        return new TxnCompletedEvent(UUID.randomUUID(), UUID.randomUUID(), "TXN-20261129-000042", type, outcome, paise,
                UUID.randomUUID(), customer, biller, Instant.now());
    }

    @Test
    void cashInReceiptInEnglishAndHindiWithExactRupees() {
        var e = event("CASH_IN", "COMPLETED", 50_050, UUID.randomUUID(), null);
        assertThat(templates.customerSms(e, Language.EN)).hasValue(
                "PaisaMitra: Rs 500.50 deposited into your wallet. Ref TXN-20261129-000042.");
        assertThat(templates.customerSms(e, Language.HI)).hasValue(
                "PaisaMitra: आपके वॉलेट में Rs 500.50 जमा किए गए। संदर्भ TXN-20261129-000042।");
    }

    @Test
    void cashOutReceiptCarriesTheFraudHelpline() {
        var e = event("CASH_OUT", "COMPLETED", 200_000, UUID.randomUUID(), null);
        assertThat(templates.customerSms(e, Language.EN).orElseThrow()).contains("Rs 2000.00", "Not you?", "1800-123-4567");
        assertThat(templates.customerSms(e, Language.HI).orElseThrow()).contains("निकाले", "1800-123-4567");
    }

    @Test
    void billPaySuccessAndReversal() {
        assertThat(templates.customerSms(event("BILL_PAY", "COMPLETED", 199_900, UUID.randomUUID(), "BSES_DELHI"),
                Language.EN).orElseThrow()).contains("BSES_DELHI", "Rs 1999.00", "successful");
        assertThat(templates.customerSms(event("BILL_PAY", "REVERSED", 199_900, UUID.randomUUID(), "BSES_DELHI"),
                Language.HI).orElseThrow()).contains("विफल", "लौटा");
    }

    @Test
    void commissionPayoutIsAnAgentPushAndSettlementHasNoCustomerSms() {
        var payout = event("COMMISSION_PAYOUT", "COMPLETED", 1_499, null, null);
        assertThat(templates.agentPush(payout)).isEqualTo("Commission of Rs 14.99 credited to your float (TXN-20261129-000042)");
        assertThat(templates.customerSms(payout, Language.EN)).isEmpty();
        assertThat(templates.customerSms(event("SETTLEMENT", "COMPLETED", 199_900, null, "BSES_DELHI"), Language.EN)).isEmpty();
    }

    @Test
    void floatTopUpIsAgentOnly() {
        var e = event("FLOAT_TOPUP", "COMPLETED", 1_000_000, null, null);
        assertThat(templates.customerSms(e, Language.EN)).isEmpty();
        assertThat(templates.agentPush(e)).isEqualTo("Float top-up of Rs 10000.00 credited (TXN-20261129-000042)");
    }
}
