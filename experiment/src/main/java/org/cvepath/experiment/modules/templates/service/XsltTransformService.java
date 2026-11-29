package org.cvepath.experiment.modules.templates.service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import org.apache.wicket.util.resource.ResourceStreamNotFoundException;
import org.apache.wicket.util.resource.StringResourceStream;
import org.apache.wicket.util.resource.XSLTResourceStream;
import org.cvepath.experiment.modules.templates.domain.DocumentTemplate;
import org.cvepath.experiment.modules.templates.domain.TemplateType;
import org.cvepath.experiment.modules.templates.persistence.TemplateRepository;
import org.springframework.stereotype.Service;

@Service
public class XsltTransformService {

    private final TemplateRepository repository;

    public XsltTransformService(TemplateRepository repository) {
        this.repository = repository;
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

        try (XSLTResourceStream result = new XSLTResourceStream(xsltResource, xmlResource);
                InputStream content = result.getInputStream()) {
            return new String(content.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException | ResourceStreamNotFoundException | RuntimeException e) {
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            throw new XsltTransformationException("Ошибка XSLT-преобразования: " + cause.getMessage(), e);
        }
    }
}
