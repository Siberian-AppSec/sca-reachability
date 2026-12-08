package org.cvepath.experiment.modules.integration.tls.api;

import org.cvepath.experiment.modules.integration.tls.api.dto.ArchiveGatewayMetadataRequest;
import org.cvepath.experiment.modules.integration.tls.api.dto.ArchiveGatewayMetadataResponse;
import org.cvepath.experiment.modules.integration.tls.api.dto.ArchiveGatewayStatusResponse;
import org.cvepath.experiment.modules.integration.tls.service.ArchiveGatewayTlsService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Запрос метаданных внешнего архива документов через устаревший HTTPS-шлюз.
 *
 * <p>Соединение с шлюзом устанавливается через BCJSSE в изолированном
 * runtime-раннере; ответ содержит метаданные архива и диагностику
 * TLS-соединения (без сертификатов и секретов).</p>
 */
@RestController
@RequestMapping("/integrations/archive-gateway")
public class ArchiveGatewayTlsController {

    private final ArchiveGatewayTlsService gatewayService;

    public ArchiveGatewayTlsController(ArchiveGatewayTlsService gatewayService) {
        this.gatewayService = gatewayService;
    }

    @PostMapping("/metadata")
    public ArchiveGatewayMetadataResponse fetchMetadata(@RequestBody ArchiveGatewayMetadataRequest request) {
        if (request.scenario() == null || request.scenario().isBlank()) {
            throw new IllegalArgumentException("scenario: обязательное поле запроса (A, B, C или D)");
        }
        return gatewayService.fetchArchiveMetadata(request.scenario().trim().toUpperCase());
    }

    @GetMapping("/status")
    public ArchiveGatewayStatusResponse status() {
        return gatewayService.status();
    }
}
