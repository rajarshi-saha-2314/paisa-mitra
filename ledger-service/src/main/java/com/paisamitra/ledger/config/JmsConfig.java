package com.paisamitra.ledger.config;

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

/** Same wire format as biller-service: JSON text + logical type id in the "_type" property. */
@Configuration
public class JmsConfig {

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

    /** Transacted: if applying a result fails (e.g. DB down), the message is redelivered rather than lost. */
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
