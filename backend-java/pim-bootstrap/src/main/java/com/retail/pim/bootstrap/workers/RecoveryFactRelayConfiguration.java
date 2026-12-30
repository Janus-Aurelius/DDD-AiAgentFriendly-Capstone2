package com.retail.pim.bootstrap.workers;

import com.retail.pim.catalog.infrastructure.persistence.RecoveryFactRelay;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.slf4j.LoggerFactory;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.kafka.KafkaProperties;
import org.springframework.boot.ssl.SslBundles;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.PlatformTransactionManager;

import javax.sql.DataSource;

/** Opt-in recovery sender. The packaged readiness application does not import this configuration. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "pim.recovery.fact-relay", havingValue = "true")
public class RecoveryFactRelayConfiguration {
    @Bean
    RecoveryFactProducer recoveryFactProducer(KafkaProperties properties, ObjectProvider<SslBundles> ssl) {
        var config = properties.buildProducerProperties(ssl.getIfAvailable());
        config.put(ProducerConfig.ACKS_CONFIG, "all");
        config.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true);
        config.put(ProducerConfig.MAX_BLOCK_MS_CONFIG, 1500);
        config.put(ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG, 2000);
        config.put(ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG, 5000);
        config.put(ProducerConfig.LINGER_MS_CONFIG, 0);
        return new RecoveryFactProducer(new DefaultKafkaProducerFactory<>(config, new StringSerializer(), new StringSerializer()));
    }

    @Bean
    RecoveryFactRelay recoveryFactRelay(JdbcTemplate jdbc, PlatformTransactionManager manager,
                                       RecoveryFactProducer producer) {
        // Keep the dedicated template local so it cannot replace the legacy auto-configured producer.
        return new RecoveryFactRelay(jdbc, new KafkaTemplate<>(producer.factory()), manager);
    }

    @Bean
    RecoveryDeliveryStatus recoveryDeliveryStatus(DataSource dataSource) {
        return new RecoveryDeliveryStatus(dataSource);
    }

    @Bean(destroyMethod = "close")
    Admin recoveryBrokerReadinessClient(RecoveryFactProducer producer) {
        return Admin.create(producer.factory().getConfigurationProperties());
    }

    @Bean
    RecoveryDeliveryReadiness recoveryDeliveryReadiness(RecoveryDeliveryStatus delivery, Admin recoveryBrokerReadinessClient) {
        return new RecoveryDeliveryReadiness(delivery, recoveryBrokerReadinessClient);
    }

    @Bean
    RecoveryFactPoller recoveryFactPoller(RecoveryFactRelay relay, RecoveryDeliveryReadiness readiness) {
        return new RecoveryFactPoller(relay, readiness);
    }

    record RecoveryFactProducer(DefaultKafkaProducerFactory<String, String> factory) implements AutoCloseable {
        @Override
        public void close() {
            factory.destroy();
        }
    }

    static class RecoveryFactPoller {
        private final RecoveryFactRelay relay;

        private final RecoveryDeliveryReadiness readiness;
        private RecoveryDeliveryReadiness.Status lastStatus;

        RecoveryFactPoller(RecoveryFactRelay relay, RecoveryDeliveryReadiness readiness) {
            this.relay = relay;
            this.readiness = readiness;
        }

        @Scheduled(fixedDelayString = "${pim.recovery.readiness-interval-ms:10000}")
        void checkReadiness() {
            var current = readiness.check();
            if (current != lastStatus) {
                LoggerFactory.getLogger(RecoveryFactPoller.class).info("Recovery delivery readiness changed to {}", current);
                lastStatus = current;
            }
        }

        @Scheduled(fixedDelayString = "${pim.recovery.fact-poll-interval-ms:2000}")
        void poll() {
            relay.relayNext();
        }
    }
}
