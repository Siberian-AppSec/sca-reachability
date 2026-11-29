package org.cvepath.experiment.modules.templates.api;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.cvepath.experiment.modules.templates.api.dto.RenderRequest;
import org.cvepath.experiment.modules.templates.api.dto.TemplateRequest;
import org.cvepath.experiment.modules.templates.api.dto.TemplateResponse;
import org.cvepath.experiment.modules.templates.api.dto.TransformRequest;
import org.cvepath.experiment.modules.templates.domain.DocumentTemplate;
import org.cvepath.experiment.modules.templates.domain.RenderedDocument;
import org.cvepath.experiment.modules.templates.domain.TemplateType;
import org.cvepath.experiment.modules.templates.service.TemplateRenderService;
import org.cvepath.experiment.modules.templates.service.TemplateService;
import org.cvepath.experiment.modules.templates.service.TemplateSubstitutionService;
import org.cvepath.experiment.modules.templates.service.XsltTransformService;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/templates")
public class TemplateController {

    private final TemplateService templateService;
    private final TemplateRenderService renderService;
    private final XsltTransformService transformService;
    private final TemplateSubstitutionService substitutionService;

    public TemplateController(TemplateService templateService,
                              TemplateRenderService renderService,
                              XsltTransformService transformService,
                              TemplateSubstitutionService substitutionService) {
        this.templateService = templateService;
        this.renderService = renderService;
        this.transformService = transformService;
        this.substitutionService = substitutionService;
    }

    @PostMapping
    public ResponseEntity<TemplateResponse> create(@RequestBody TemplateRequest request) {
        DocumentTemplate template = templateService.create(request.name(), request.type(), request.content());
        return ResponseEntity
                .created(URI.create("/templates/" + template.id()))
                .body(TemplateResponse.from(template));
    }

    @GetMapping
    public List<TemplateResponse> list() {
        return templateService.list().stream()
                .map(TemplateResponse::from)
                .toList();
    }

    @GetMapping("/{id}")
    public TemplateResponse get(@PathVariable String id) {
        return TemplateResponse.from(templateService.get(id));
    }

    @PutMapping("/{id}")
    public TemplateResponse update(@PathVariable String id, @RequestBody TemplateRequest request) {
        return TemplateResponse.from(
                templateService.update(id, request.name(), request.type(), request.content()));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable String id) {
        templateService.delete(id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/render")
    public ResponseEntity<String> render(@PathVariable String id, @RequestBody RenderRequest request) {
        RenderedDocument rendered = renderService.render(id, request.variables());
        return ResponseEntity.ok()
                .contentType(mediaType(rendered.type()))
                .body(rendered.content());
    }

    @PostMapping("/{id}/transform")
    public ResponseEntity<String> transform(@PathVariable String id, @RequestBody TransformRequest request) {
        String result = transformService.transform(id, request.xml());
        return ResponseEntity.ok()
                .contentType(new MediaType(MediaType.TEXT_PLAIN, StandardCharsets.UTF_8))
                .body(result);
    }

    @PostMapping("/{id}/substitute")
    public ResponseEntity<String> substitute(@PathVariable String id) {
        String result = substitutionService.substitute(id);
        return ResponseEntity.ok()
                .contentType(new MediaType(MediaType.TEXT_PLAIN, StandardCharsets.UTF_8))
                .body(result);
    }

    private MediaType mediaType(TemplateType type) {
        return switch (type) {
            case TEXT -> new MediaType(MediaType.TEXT_PLAIN, StandardCharsets.UTF_8);
            case HTML -> new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8);
            case XML -> new MediaType(MediaType.APPLICATION_XML, StandardCharsets.UTF_8);
            case XSLT -> throw new IllegalStateException("Тип XSLT не поддерживает рендеринг Thymeleaf");
        };
    }
}
