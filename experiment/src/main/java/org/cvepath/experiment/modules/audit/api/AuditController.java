package org.cvepath.experiment.modules.audit.api;

import java.util.List;

import org.cvepath.experiment.modules.audit.api.dto.AuditEventResponse;
import org.cvepath.experiment.modules.audit.service.AuditService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/audit")
public class AuditController {

    private final AuditService auditService;

    public AuditController(AuditService auditService) {
        this.auditService = auditService;
    }

    @GetMapping("/events")
    public List<AuditEventResponse> events() {
        return auditService.events().stream()
                .map(AuditEventResponse::from)
                .toList();
    }
}
