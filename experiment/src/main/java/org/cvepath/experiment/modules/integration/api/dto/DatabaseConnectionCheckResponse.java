package org.cvepath.experiment.modules.integration.api.dto;

import org.cvepath.experiment.modules.integration.domain.DatabaseConnectionCheckResult;

public record DatabaseConnectionCheckResponse(boolean connected, int queryResult) {

    public static DatabaseConnectionCheckResponse from(DatabaseConnectionCheckResult result) {
        return new DatabaseConnectionCheckResponse(result.connected(), result.queryResult());
    }
}
