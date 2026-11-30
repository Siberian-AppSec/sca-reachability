package org.cvepath.experiment.modules.templates.service;

import java.io.StringWriter;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;

import org.cvepath.experiment.modules.audit.domain.AuditAction;
import org.cvepath.experiment.modules.audit.domain.AuditResourceType;
import org.cvepath.experiment.modules.audit.service.AuditService;
import org.cvepath.experiment.modules.templates.domain.DocumentTemplate;
import org.cvepath.experiment.modules.templates.domain.RenderedDocument;
import org.cvepath.experiment.modules.templates.domain.TemplateType;
import org.cvepath.experiment.modules.templates.persistence.TemplateRepository;
import org.springframework.stereotype.Service;
import org.thymeleaf.ITemplateEngine;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.StringTemplateResolver;

@Service
public class TemplateRenderService {

    private final TemplateRepository repository;
    private final AuditService auditService;
    private final Map<TemplateType, TemplateEngine> engines = new EnumMap<>(TemplateType.class);

    public TemplateRenderService(TemplateRepository repository, AuditService auditService) {
        this.repository = repository;
        this.auditService = auditService;
        for (TemplateType type : EnumSet.of(TemplateType.TEXT, TemplateType.HTML, TemplateType.XML)) {
            TemplateEngine engine = new TemplateEngine();
            StringTemplateResolver resolver = new StringTemplateResolver();
            resolver.setTemplateMode(TemplateMode.valueOf(type.name()));
            engine.setTemplateResolver(resolver);
            engines.put(type, engine);
        }
    }

    public RenderedDocument render(String id, Map<String, Object> variables) {
        DocumentTemplate template = repository.findById(id)
                .orElseThrow(() -> new TemplateNotFoundException(id));
        if (template.type() == TemplateType.XSLT) {
            throw new IllegalArgumentException(
                    "Шаблон типа XSLT не поддерживает рендеринг Thymeleaf; используйте POST /templates/{id}/transform");
        }

        Context context = new Context();
        if (variables != null) {
            context.setVariables(variables);
        }

        ITemplateEngine engine = engines.get(template.type());
        StringWriter writer = new StringWriter();
        engine.process(template.content(), context, writer);
        RenderedDocument rendered = new RenderedDocument(writer.toString(), template.type());
        auditService.record(AuditAction.TEMPLATE_RENDERED, AuditResourceType.TEMPLATE,
                template.id(), "Выполнен рендеринг шаблона Thymeleaf");
        return rendered;
    }
}
