package com.retail.pim.bootstrap.workers;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.retail.pim.catalog.application.services.BatchComponentCoordinator;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.PlatformTransactionManager;

/** Polls the committed fact journal for an explicit, isolated set of synthetic component families. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = {"pim.recovery.bundle-lab", "pim.recovery.fact-outbox"}, havingValue = "true")
public class BundleReconciliationLab {

    @Bean
    Runner bundleReconciliationRunner(NamedParameterJdbcOperations jdbc, ObjectMapper json,
                                      PlatformTransactionManager transactions,
                                      @Value("${pim.recovery.bundle-lab-families:}") List<UUID> families) {
        return new Runner(new BatchComponentCoordinator(jdbc, json, transactions), families);
    }

    public record Runner(BatchComponentCoordinator coordinator, List<UUID> families) {
        private static final Logger log = LoggerFactory.getLogger(Runner.class);

        public Runner {
            families = families.stream().distinct().toList();
        }

        @Scheduled(fixedDelayString = "${pim.recovery.bundle-lab-interval-ms:1000}")
        public void reconcileConfiguredFamilies() {
            for (UUID family : families) {
                try {
                    if (pollCommittedFacts(family).state() == BatchComponentCoordinator.State.GAP) {
                        log.warn("Bundle lab requires the missing Catalog fact for family {}", family);
                    }
                } catch (org.springframework.dao.TransientDataAccessException
                         | org.springframework.transaction.TransactionTimedOutException retryable) {
                    log.warn("Bundle lab will retry reconciliation for family {}", family);
                }
            }
        }

        public BatchComponentCoordinator.Batch pollCommittedFacts(UUID componentFamily) {
            if (!families.contains(componentFamily)) {
                throw new IllegalArgumentException("Component family is outside the configured bundle lab");
            }
            return coordinator.reconcileNext(componentFamily);
        }
    }
}
