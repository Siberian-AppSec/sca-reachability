package org.cvepath.experiment.modules.integration.api.dto;

public record DatabaseConnectionCheckRequest(
        String driverClassName,
        String jdbcUrl,
        String username,
        String password) {
}
