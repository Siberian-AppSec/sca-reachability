package org.cvepath.experiment.modules.integration.tls.api.dto;

import java.util.List;

/** Состояние TLS-лаборатории устаревшего шлюза архива. */
public record ArchiveGatewayStatusResponse(
        String component,
        String labHome,
        boolean classesAvailable,
        boolean vulnerableClasspathAvailable,
        boolean fixedClasspathAvailable,
        String workDir,
        String javaExecutable,
        String gatewayHostname,
        List<String> scenarios) {
}
