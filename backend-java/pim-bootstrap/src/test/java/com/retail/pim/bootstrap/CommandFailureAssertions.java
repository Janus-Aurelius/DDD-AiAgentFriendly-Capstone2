package com.retail.pim.bootstrap;

import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

final class CommandFailureAssertions {
    private CommandFailureAssertions() {}

    static void assertRecorded(ApplicationContext app, String... operations) {
        var recorded = app.getBean(JdbcTemplate.class).queryForList(
                "SELECT DISTINCT operation FROM pim_security.command_failure", String.class);
        assertThat(recorded).contains(operations);
    }
}
