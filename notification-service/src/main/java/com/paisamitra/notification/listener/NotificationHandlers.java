package com.paisamitra.notification.listener;

import com.paisamitra.common.events.LowFloatEvent;
import com.paisamitra.common.events.TxnCompletedEvent;
import com.paisamitra.notification.client.ContactClient;
import com.paisamitra.notification.client.ContactClient.CustomerContact;
import com.paisamitra.notification.provider.Providers.PushProvider;
import com.paisamitra.notification.provider.Providers.SmsProvider;
import com.paisamitra.notification.store.NotificationStore;
import com.paisamitra.notification.template.Language;
import com.paisamitra.notification.template.MessageTemplates;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.Optional;

/**
 * What each queue's consumer does. Pattern for every side effect: CLAIM (unique insert) → SEND → on failure RELEASE
 * and rethrow (SQS redelivers; after 5 failed receives the message goes to the queue's DLQ).
 *
 * <p>Trade-off: if the process dies between claim and send, that one SMS is lost. The alternative, send then
 * record, would instead risk duplicate SMS on every redelivery. For receipts, "at most one SMS per event" won.
 */
@Service
public class NotificationHandlers {

    private static final Logger log = LoggerFactory.getLogger(NotificationHandlers.class);

    private final ContactClient contacts;
    private final MessageTemplates templates;
    private final SmsProvider sms;
    private final PushProvider push;
    private final NotificationStore store;
    private final Clock clock;

    public NotificationHandlers(ContactClient contacts, MessageTemplates templates, SmsProvider sms, PushProvider push,
                                NotificationStore store, Clock clock) {
        this.contacts = contacts;
        this.templates = templates;
        this.sms = sms;
        this.push = push;
        this.store = store;
        this.clock = clock;
    }

    public void customerSms(TxnCompletedEvent e) {
        if (e.customerId() == null) {
            return;   // top-ups and walk-in bill payments have no customer to notify
        }
        CustomerContact contact = contacts.contact(e.customerId());
        Language language = contact.preferredLanguage() == null ? Language.HI : contact.preferredLanguage();
        Optional<String> text = templates.customerSms(e, language);
        if (text.isEmpty()) {
            return;
        }
        if (!store.claim(e.eventId(), "SMS", contact.phone(), language.name(), text.get(), e.reference(), clock.instant())) {
            log.info("Duplicate event {}: SMS already sent", e.eventId());
            return;
        }
        try {
            sms.send(contact.phone(), text.get());
        } catch (RuntimeException ex) {
            store.release(e.eventId(), "SMS");
            throw ex;
        }
    }

    public void agentPush(TxnCompletedEvent e) {
        if (e.agentId() == null) {
            return;   // biller settlements are platform-to-biller: no agent to notify (still audited)
        }
        String text = templates.agentPush(e);
        if (!store.claim(e.eventId(), "PUSH", e.agentId().toString(), Language.EN.name(), text, e.reference(),
                clock.instant())) {
            return;
        }
        try {
            push.send(e.agentId().toString(), text);
        } catch (RuntimeException ex) {
            store.release(e.eventId(), "PUSH");
            throw ex;
        }
    }

    public void audit(TxnCompletedEvent e, String rawPayload) {
        store.audit(e.eventId(), "TxnCompleted", e.txnId(), rawPayload, clock.instant());
    }

    public void lowFloat(LowFloatEvent e) {
        if (store.lowFloatAlert(e.eventId(), e.agentId(), e.balancePaise(), e.thresholdPaise(), e.txnId(),
                clock.instant())) {
            log.warn("LOW FLOAT: agent {} at {} paise (threshold {})", e.agentId(), e.balancePaise(), e.thresholdPaise());
        }
    }
}
