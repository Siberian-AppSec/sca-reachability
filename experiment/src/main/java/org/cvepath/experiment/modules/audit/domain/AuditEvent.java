package org.cvepath.experiment.modules.audit.domain;

import java.time.LocalDateTime;

public record AuditEvent(
        String id,
        LocalDateTime eventTime,
        String actor,
        AuditAction action,
        AuditResourceType resourceType,
        String resourceId,
        String details) {
}
