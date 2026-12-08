package org.cvepath.experiment.modules.integration.domain;

public record DatabaseConnectionCheckResult(boolean connected, int queryResult) {
}
