package org.cvepath.experiment.modules.audit.api.dto;

import java.time.LocalDateTime;

import org.cvepath.experiment.modules.audit.domain.AuditEvent;

public record AuditEventResponse(
        String id,
        LocalDateTime eventTime,
        String actor,
        String action,
        String resourceType,
        String resourceId,
        String details) {

    public static AuditEventResponse from(AuditEvent event) {
        return new AuditEventResponse(
                event.id(),
                event.eventTime(),
                event.actor(),
                event.action().name(),
                event.resourceType().name(),
                event.resourceId(),
                event.details());
    }
}
