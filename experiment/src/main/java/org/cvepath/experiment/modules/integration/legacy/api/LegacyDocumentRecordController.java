package org.cvepath.experiment.modules.integration.legacy.api;

import java.util.List;

import org.cvepath.experiment.modules.integration.legacy.api.dto.LegacyDocumentDeleteResponse;
import org.cvepath.experiment.modules.integration.legacy.api.dto.LegacyDocumentRecordRequest;
import org.cvepath.experiment.modules.integration.legacy.api.dto.LegacyDocumentRecordResponse;
import org.cvepath.experiment.modules.integration.legacy.domain.LegacyDocumentRecord;
import org.cvepath.experiment.modules.integration.legacy.service.LegacyImportService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/integrations/legacy-records")
public class LegacyDocumentRecordController {

    private final LegacyImportService importService;

    public LegacyDocumentRecordController(LegacyImportService importService) {
        this.importService = importService;
    }

    @PostMapping
    public LegacyDocumentRecordResponse register(@RequestBody LegacyDocumentRecordRequest request) {
        if (request.id() == null || request.id().isBlank()) {
            throw new IllegalArgumentException("id: обязательное поле (идентификатор внешней системы)");
        }
        if (request.sourceSystem() == null || request.sourceSystem().isBlank()) {
            throw new IllegalArgumentException("sourceSystem: обязательное поле");
        }
        if (request.title() == null || request.title().isBlank()) {
            throw new IllegalArgumentException("title: обязательное поле");
        }
        String kind = request.kind() == null || request.kind().isBlank()
                ? LegacyImportService.KIND_DOCUMENT
                : request.kind();
        if (!LegacyImportService.KIND_DOCUMENT.equals(kind) && !LegacyImportService.KIND_ATTACHMENT.equals(kind)) {
            throw new IllegalArgumentException("kind: ожидается DOCUMENT или ATTACHMENT");
        }
        if (LegacyImportService.KIND_ATTACHMENT.equals(kind)
                && (request.fileName() == null || request.fileName().isBlank())) {
            throw new IllegalArgumentException("fileName: обязательное поле для записи типа ATTACHMENT");
        }
        LegacyDocumentRecord record = importService.register(request.id(), request.sourceSystem(),
                request.title(), kind, request.fileName(), request.sizeBytes());
        return LegacyDocumentRecordResponse.from(record);
    }

    @GetMapping
    public List<LegacyDocumentRecordResponse> list(@RequestParam(value = "sourceSystem", required = false) String sourceSystem) {
        return importService.records(sourceSystem).stream()
                .map(LegacyDocumentRecordResponse::from)
                .toList();
    }

    @DeleteMapping("/by-source")
    public LegacyDocumentDeleteResponse deleteBySource(@RequestParam("sourceSystem") String sourceSystem) {
        if (sourceSystem == null || sourceSystem.isBlank()) {
            throw new IllegalArgumentException("sourceSystem: обязательный параметр");
        }
        return new LegacyDocumentDeleteResponse(importService.deleteBySource(sourceSystem));
    }
}
