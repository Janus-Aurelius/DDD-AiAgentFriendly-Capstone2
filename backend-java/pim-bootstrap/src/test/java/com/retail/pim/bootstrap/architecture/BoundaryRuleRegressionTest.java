package com.retail.pim.bootstrap.architecture;

import com.retail.pim.syndication.domain.ForbiddenArchitectureFixture;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class BoundaryRuleRegressionTest {
    @Test
    void detectsPrivateRepositoryAndSpringDependencyInDomain() {
        var fixture = new ClassFileImporter().importClasses(ForbiddenArchitectureFixture.class);
        assertThat(ArchUnitBoundaryTest.contextApiBoundary.evaluate(fixture).getFailureReport().getDetails())
                .anyMatch(detail -> detail.contains("ProductRepository"));
        assertThat(ArchUnitBoundaryTest.domainFrameworkBoundary.evaluate(fixture).getFailureReport().getDetails())
                .anyMatch(detail -> detail.contains("org.springframework.transaction.annotation.Transactional"));
    }
}
