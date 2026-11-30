package org.cvepath.experiment.modules.audit.service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import org.cvepath.experiment.modules.audit.domain.AuditAction;
import org.cvepath.experiment.modules.audit.domain.AuditEvent;
import org.cvepath.experiment.modules.audit.domain.AuditResourceType;
import org.cvepath.experiment.modules.audit.persistence.AuditEventRepository;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

@Service
public class AuditService {

    private final AuditEventRepository repository;

    public AuditService(AuditEventRepository repository) {
        this.repository = repository;
    }

    public void record(AuditAction action, AuditResourceType resourceType, String resourceId, String details) {
        repository.insert(new AuditEvent(
                UUID.randomUUID().toString(),
                LocalDateTime.now(),
                currentActor(),
                action,
                resourceType,
                resourceId,
                details));
    }

    public List<AuditEvent> events() {
        return repository.findAll();
    }

    private String currentActor() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            return "anonymous";
        }
        String name = authentication.getName();
        return name == null || name.isBlank() ? "anonymous" : name;
    }
}
