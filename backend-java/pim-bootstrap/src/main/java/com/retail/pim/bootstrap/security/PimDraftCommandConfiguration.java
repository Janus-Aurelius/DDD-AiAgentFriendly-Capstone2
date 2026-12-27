package com.retail.pim.bootstrap.security;

import com.retail.pim.catalog.application.services.AuditedDraftCreation;
import com.retail.pim.catalog.application.services.ProductLifecycleService;
import com.retail.pim.catalog.infrastructure.persistence.PostgresDraftCreationJournal;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

/** Opt-in assembly for the guarded Catalog draft transaction. */
@Configuration(proxyBeanMethods = false)
public class PimDraftCommandConfiguration {
    @Bean
    AuditedDraftCreation auditedDraftCreation(ProductLifecycleService lifecycle, JdbcTemplate jdbc) {
        return new AuditedDraftCreation(lifecycle, new PostgresDraftCreationJournal(jdbc));
    }
}
