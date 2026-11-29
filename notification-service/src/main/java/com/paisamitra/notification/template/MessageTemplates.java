package com.paisamitra.notification.template;

import com.paisamitra.common.dto.Money;
import com.paisamitra.common.events.TxnCompletedEvent;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * Customer SMS in English or Hindi, and agent push notifications. Amounts are formatted from paise only here, at
 * the very edge (money is never a decimal anywhere else in the system).
 */
@Component
public class MessageTemplates {

    static final String HELPLINE = "1800-123-4567";

    /** Customer receipt, or empty if this kind of event doesn't concern a customer (e.g. agent float top-up). */
    public Optional<String> customerSms(TxnCompletedEvent e, Language language) {
        String amount = Money.toRupeeString(e.amountPaise());
        String ref = e.reference();
        String biller = e.billerCode();
        boolean reversed = "REVERSED".equals(e.outcome());
        String text = switch (e.type()) {
            case "CASH_IN" -> language == Language.HI
                    ? "PaisaMitra: आपके वॉलेट में Rs %s जमा किए गए। संदर्भ %s।".formatted(amount, ref)
                    : "PaisaMitra: Rs %s deposited into your wallet. Ref %s.".formatted(amount, ref);
            case "CASH_OUT" -> language == Language.HI
                    ? "PaisaMitra: आपके वॉलेट से Rs %s नकद निकाले गए। संदर्भ %s। आपने नहीं किया? %s पर कॉल करें।"
                            .formatted(amount, ref, HELPLINE)
                    : "PaisaMitra: Rs %s withdrawn from your wallet as cash. Ref %s. Not you? Call %s."
                            .formatted(amount, ref, HELPLINE);
            case "BILL_PAY" -> reversed
                    ? (language == Language.HI
                    ? "PaisaMitra: आपका %s बिल भुगतान Rs %s विफल रहा। राशि आपके एजेंट को लौटा दी गई है। संदर्भ %s।"
                            .formatted(biller, amount, ref)
                    : "PaisaMitra: Your %s bill payment of Rs %s failed. The amount was returned to your agent. Ref %s."
                            .formatted(biller, amount, ref))
                    : (language == Language.HI
                    ? "PaisaMitra: आपका %s बिल भुगतान Rs %s सफल रहा। संदर्भ %s।".formatted(biller, amount, ref)
                    : "PaisaMitra: Your %s bill payment of Rs %s was successful. Ref %s.".formatted(biller, amount, ref));
            default -> null;
        };
        return Optional.ofNullable(text);
    }

    /** Agent app push (English: the agent dashboard's language). */
    public String agentPush(TxnCompletedEvent e) {
        String amount = Money.formatRupees(e.amountPaise());
        return switch (e.type()) {
            case "FLOAT_TOPUP" -> "Float top-up of %s credited (%s)".formatted(amount, e.reference());
            case "CASH_IN" -> "Cash-in of %s completed (%s)".formatted(amount, e.reference());
            case "CASH_OUT" -> "Cash-out of %s completed (%s)".formatted(amount, e.reference());
            case "COMMISSION_PAYOUT" -> "Commission of %s credited to your float (%s)".formatted(amount, e.reference());
            case "BILL_PAY" -> "REVERSED".equals(e.outcome())
                    ? "%s bill of %s FAILED: refunded to your float (%s)".formatted(e.billerCode(), amount, e.reference())
                    : "%s bill of %s paid (%s)".formatted(e.billerCode(), amount, e.reference());
            default -> "%s %s %s (%s)".formatted(e.type(), e.outcome(), amount, e.reference());
        };
    }
}
