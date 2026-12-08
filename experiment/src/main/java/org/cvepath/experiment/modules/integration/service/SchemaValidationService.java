package org.cvepath.experiment.modules.integration.service;

import java.util.List;

import org.apache.commons.lang3.ClassUtils;
import org.cvepath.experiment.modules.integration.api.dto.SchemaValidationRequest;
import org.cvepath.experiment.modules.integration.domain.SchemaValidationResult;
import org.cvepath.experiment.modules.integration.domain.SchemaValidationResult.SchemaFieldResult;
import org.springframework.stereotype.Service;

@Service
public class SchemaValidationService {

    public SchemaValidationResult validate(SchemaValidationRequest request) {
        List<SchemaFieldResult> fields = request.fields().stream()
                .map(this::resolveField)
                .toList();
        boolean valid = fields.stream().allMatch(SchemaFieldResult::resolved);
        return new SchemaValidationResult(valid, fields);
    }

    private SchemaFieldResult resolveField(SchemaValidationRequest.SchemaField field) {
        String javaType = field.javaType();
        boolean resolved;
        try {
            ClassUtils.getClass(Thread.currentThread().getContextClassLoader(), javaType, false);
            resolved = true;
        } catch (ClassNotFoundException e) {
            resolved = false;
        }
        return new SchemaFieldResult(field.name(), javaType, resolved);
    }
}
