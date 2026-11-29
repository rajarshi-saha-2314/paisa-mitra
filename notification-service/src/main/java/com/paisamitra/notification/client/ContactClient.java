package com.paisamitra.notification.client;

import com.paisamitra.common.security.InternalApi;
import com.paisamitra.notification.config.NotificationProperties;
import com.paisamitra.notification.template.Language;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.UUID;

/**
 * Looks up a customer's phone and preferred language in identity-service at send time. Events never carry
 * personal data, so a phone number exists only in identity's database and in the SMS we actually send.
 */
public interface ContactClient {

    CustomerContact contact(UUID customerId);

    record CustomerContact(UUID customerId, String phone, String fullName, Language preferredLanguage) {
    }

    @Component
    class Http implements ContactClient {
        private final RestClient rest;

        public Http(RestClient.Builder builder, NotificationProperties props) {
            var factory = new SimpleClientHttpRequestFactory();
            factory.setConnectTimeout(Duration.ofSeconds(2));
            factory.setReadTimeout(Duration.ofSeconds(3));
            this.rest = builder.clone().baseUrl(props.identity().baseUrl()).requestFactory(factory)
                    .defaultHeader(InternalApi.TOKEN_HEADER, props.identity().internalApiToken()).build();
        }

        /** Any failure throws: the SQS message is NOT acknowledged and will be retried (then dead-lettered). */
        @Override
        public CustomerContact contact(UUID customerId) {
            return rest.get().uri("/internal/v1/customers/{id}/contact", customerId).retrieve()
                    .body(CustomerContact.class);
        }
    }
}
