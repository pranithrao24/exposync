package com.exposync.common;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.sql.DataSource;
import java.sql.SQLException;

@RestController
public class DatabaseReadinessController {

    private final ObjectProvider<DataSource> dataSources;

    public DatabaseReadinessController(ObjectProvider<DataSource> dataSources) {
        this.dataSources = dataSources;
    }

    @GetMapping("/api/v1/health/db")
    public ResponseEntity<Readiness> databaseReadiness() {
        DataSource dataSource = dataSources.getIfAvailable();
        if (dataSource != null) {
            try (var connection = dataSource.getConnection()) {
                if (connection.isValid(2)) {
                    return ResponseEntity.ok(new Readiness("UP"));
                }
            } catch (SQLException ignored) {
                // The public response is intentionally independent of the JDBC error.
            }
        }
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(new Readiness("DOWN"));
    }

    public record Readiness(String status) {
    }
}
