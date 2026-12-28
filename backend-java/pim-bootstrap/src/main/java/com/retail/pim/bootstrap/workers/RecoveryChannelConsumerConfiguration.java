package com.retail.pim.bootstrap.workers;

import com.retail.pim.syndication.infrastructure.database.RecoveryChannelInbox;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.kafka.KafkaProperties;
import org.springframework.boot.ssl.SslBundles;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;
import java.util.Map;

@Configuration(proxyBeanMethods = false)
@EnableKafka
@ConditionalOnProperty(name = "pim.recovery.channel-consumer", havingValue = "true")
public class RecoveryChannelConsumerConfiguration {
    @Bean
    ConcurrentKafkaListenerContainerFactory<String, String> recoveryChannelFactory(
            KafkaProperties properties, ObjectProvider<SslBundles> ssl) {
        var config = properties.buildConsumerProperties(ssl.getIfAvailable());
        config.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        config.put(ConsumerConfig.ALLOW_AUTO_CREATE_TOPICS_CONFIG, false);
        config.putIfAbsent(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "none");
        var factory = new ConcurrentKafkaListenerContainerFactory<String, String>();
        factory.setConsumerFactory(new DefaultKafkaConsumerFactory<>(config,
                new StringDeserializer(), new StringDeserializer()));
        factory.getContainerProperties().setAckMode(ContainerProperties.AckMode.RECORD);
        var errors = new DefaultErrorHandler(new FixedBackOff(1000, FixedBackOff.UNLIMITED_ATTEMPTS));
        errors.setClassifications(Map.of(), true);
        errors.setAckAfterHandle(false);
        factory.setCommonErrorHandler(errors);
        return factory;
    }

    @Bean
    ChannelListener recoveryChannelListener(RecoveryChannelInbox inbox) {
        return new ChannelListener(inbox);
    }

    static class ChannelListener {
        private final RecoveryChannelInbox inbox;

        ChannelListener(RecoveryChannelInbox inbox) {
            this.inbox = inbox;
        }

        @KafkaListener(id = "pimRecoveryChannel", topics = RecoveryChannelInbox.TOPIC,
                groupId = RecoveryChannelInbox.GROUP, containerFactory = "recoveryChannelFactory",
                autoStartup = "${pim.recovery.channel-consumer-start:true}")
        void receive(ConsumerRecord<String, String> record) {
            inbox.accept(record);
        }
    }
}
