package org.cvepath.experiment.modules.templates.service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import org.apache.wicket.util.resource.ResourceStreamNotFoundException;
import org.apache.wicket.util.resource.StringResourceStream;
import org.apache.wicket.util.resource.XSLTResourceStream;
import org.cvepath.experiment.modules.audit.domain.AuditAction;
import org.cvepath.experiment.modules.audit.domain.AuditResourceType;
import org.cvepath.experiment.modules.audit.service.AuditService;
import org.cvepath.experiment.modules.templates.domain.DocumentTemplate;
import org.cvepath.experiment.modules.templates.domain.TemplateType;
import org.cvepath.experiment.modules.templates.persistence.TemplateRepository;
import org.springframework.stereotype.Service;

@Service
public class XsltTransformService {

    private final TemplateRepository repository;
    private final AuditService auditService;

    public XsltTransformService(TemplateRepository repository, AuditService auditService) {
        this.repository = repository;
        this.auditService = auditService;
    }

    public String transform(String id, String xml) {
        DocumentTemplate template = repository.findById(id)
                .orElseThrow(() -> new TemplateNotFoundException(id));
        if (template.type() != TemplateType.XSLT) {
            throw new IllegalArgumentException(
                    "XSLT-преобразование применимо только к шаблонам типа XSLT, получен: " + template.type());
        }
        if (xml == null || xml.isBlank()) {
            throw new IllegalArgumentException("XML-документ обязателен");
        }

        StringResourceStream xsltResource = new StringResourceStream(template.content());
        xsltResource.setCharset(StandardCharsets.UTF_8);
        StringResourceStream xmlResource = new StringResourceStream(xml);
        xmlResource.setCharset(StandardCharsets.UTF_8);

        String transformed;
        try (XSLTResourceStream result = new XSLTResourceStream(xsltResource, xmlResource);
                InputStream content = result.getInputStream()) {
            transformed = new String(content.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException | ResourceStreamNotFoundException | RuntimeException e) {
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            throw new XsltTransformationException("Ошибка XSLT-преобразования: " + cause.getMessage(), e);
        }
        auditService.record(AuditAction.TEMPLATE_TRANSFORMED, AuditResourceType.TEMPLATE,
                template.id(), "Выполнено XSLT-преобразование");
        return transformed;
    }
}
