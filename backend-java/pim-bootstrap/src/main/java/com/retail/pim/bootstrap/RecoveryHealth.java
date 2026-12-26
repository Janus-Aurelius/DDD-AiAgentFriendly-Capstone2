package com.retail.pim.bootstrap;

import java.sql.SQLException;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class RecoveryHealth implements InitializingBean {

    private final DataSource dataSource;

    RecoveryHealth(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public void afterPropertiesSet() {
        if (!databaseReady()) {
            throw new IllegalStateException("Recovery database is unavailable");
        }
    }

    @GetMapping("/health")
    ResponseEntity<Map<String, Object>> readiness() {
        boolean ready = databaseReady();
        return ResponseEntity.status(ready ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE)
                .body(Map.of("status", ready ? "UP" : "DOWN", "capabilities", List.of("readiness")));
    }

    private boolean databaseReady() {
        try (var connection = dataSource.getConnection()) {
            return connection.isValid(2);
        } catch (SQLException unavailable) {
            return false;
        }
    }
}
