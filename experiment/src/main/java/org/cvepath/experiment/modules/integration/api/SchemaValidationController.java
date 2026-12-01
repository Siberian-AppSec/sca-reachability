package org.cvepath.experiment.modules.integration.api;

import org.cvepath.experiment.modules.integration.api.dto.SchemaValidationRequest;
import org.cvepath.experiment.modules.integration.api.dto.SchemaValidationResponse;
import org.cvepath.experiment.modules.integration.service.SchemaValidationService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/integrations/schemas")
public class SchemaValidationController {

    private final SchemaValidationService validationService;

    public SchemaValidationController(SchemaValidationService validationService) {
        this.validationService = validationService;
    }

    @PostMapping("/validate")
    public SchemaValidationResponse validate(@RequestBody SchemaValidationRequest request) {
        if (request.fields() == null || request.fields().isEmpty()) {
            throw new IllegalArgumentException("fields: обязательный список полей схемы");
        }
        for (SchemaValidationRequest.SchemaField field : request.fields()) {
            if (field == null) {
                throw new IllegalArgumentException("fields: элемент списка не может быть null");
            }
            if (field.name() == null || field.name().isBlank()) {
                throw new IllegalArgumentException("name: обязательное поле каждого элемента fields");
            }
            if (field.javaType() == null || field.javaType().isBlank()) {
                throw new IllegalArgumentException("javaType: обязательное поле каждого элемента fields");
            }
        }
        return SchemaValidationResponse.from(validationService.validate(request));
    }
}
