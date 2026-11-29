package com.paisamitra.biller.config;

import com.paisamitra.common.events.BillerDispatchMessage;
import com.paisamitra.common.events.BillerResultMessage;
import com.paisamitra.common.events.JmsQueues;
import jakarta.jms.ConnectionFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jms.config.DefaultJmsListenerContainerFactory;
import org.springframework.jms.support.converter.JacksonJsonMessageConverter;
import org.springframework.jms.support.converter.MessageConverter;
import org.springframework.jms.support.converter.MessageType;

import java.util.Map;

@Configuration
public class JmsConfig {

    /**
     * JSON text messages with a LOGICAL type id in the {@code _type} property ("BillerDispatch", not a Java class
     * name), so ledger and biller can evolve their packages independently. Boot's JmsTemplate picks this bean up.
     */
    @Bean
    public MessageConverter jmsMessageConverter() {
        JacksonJsonMessageConverter converter = new JacksonJsonMessageConverter();
        converter.setTargetType(MessageType.TEXT);
        converter.setTypeIdPropertyName(JmsQueues.TYPE_PROPERTY);
        converter.setTypeIdMappings(Map.of(
                JmsQueues.TYPE_DISPATCH, BillerDispatchMessage.class,
                JmsQueues.TYPE_RESULT, BillerResultMessage.class));
        return converter;
    }

    /**
     * Transacted sessions: if a listener throws, the message is NOT acknowledged; Artemis redelivers it with the
     * backoff configured in broker.xml and, after the max attempts, moves it to the DLQ. That's the retry
     * mechanism for "biller unreachable".
     */
    @Bean
    public DefaultJmsListenerContainerFactory jmsListenerContainerFactory(ConnectionFactory connectionFactory,
                                                                          MessageConverter jmsMessageConverter) {
        DefaultJmsListenerContainerFactory factory = new DefaultJmsListenerContainerFactory();
        factory.setConnectionFactory(connectionFactory);
        factory.setMessageConverter(jmsMessageConverter);
        factory.setSessionTransacted(true);
        factory.setConcurrency("1-5");
        return factory;
    }
}
