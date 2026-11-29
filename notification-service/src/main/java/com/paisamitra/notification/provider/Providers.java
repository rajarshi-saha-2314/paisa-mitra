package com.paisamitra.notification.provider;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Delivery channels. Real implementations would call an SMS gateway (e.g. a DLT-registered Indian SMS provider) and
 * FCM; the mocks only log. Every sent message is also stored in sent_notifications, which the ops dashboard shows.
 */
public final class Providers {

    private Providers() {
    }

    public interface SmsProvider {
        void send(String phone, String text);
    }

    public interface PushProvider {
        void send(String agentId, String text);
    }

    @Component
    public static class MockSmsProvider implements SmsProvider {
        private static final Logger log = LoggerFactory.getLogger(MockSmsProvider.class);

        @Override
        public void send(String phone, String text) {
            // Masked phone in logs; the full text is visible to ops in sent_notifications.
            log.info("[MOCK SMS] to {}******{}: {}", phone.substring(0, Math.min(3, phone.length())),
                    phone.substring(Math.max(0, phone.length() - 4)), text);
        }
    }

    @Component
    public static class MockPushProvider implements PushProvider {
        private static final Logger log = LoggerFactory.getLogger(MockPushProvider.class);

        @Override
        public void send(String agentId, String text) {
            log.info("[MOCK PUSH] to agent {}: {}", agentId, text);
        }
    }
}
