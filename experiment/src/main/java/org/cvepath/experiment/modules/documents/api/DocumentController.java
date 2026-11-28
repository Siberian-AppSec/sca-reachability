package org.cvepath.experiment.modules.documents.api;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;

import org.cvepath.experiment.modules.documents.api.dto.DocumentResponse;
import org.cvepath.experiment.modules.documents.domain.Document;
import org.cvepath.experiment.modules.documents.service.DocumentService;
import org.cvepath.experiment.modules.documents.service.DocumentStorageException;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/documents")
public class DocumentController {

    private final DocumentService documentService;

    public DocumentController(DocumentService documentService) {
        this.documentService = documentService;
    }

    @PostMapping
    public ResponseEntity<DocumentResponse> upload(@RequestParam("file") MultipartFile file,
                                                   @RequestParam(value = "title", required = false) String title) {
        Document document;
        try {
            document = documentService.upload(
                    file.getInputStream(),
                    file.getSize(),
                    file.getOriginalFilename(),
                    file.getContentType(),
                    title);
        } catch (IOException e) {
            throw new DocumentStorageException("Не удалось прочитать загруженный файл", e);
        }
        return ResponseEntity
                .created(URI.create("/documents/" + document.id()))
                .body(DocumentResponse.from(document));
    }

    @GetMapping
    public List<DocumentResponse> list() {
        return documentService.list().stream()
                .map(DocumentResponse::from)
                .toList();
    }

    @GetMapping("/{id}")
    public DocumentResponse get(@PathVariable String id) {
        return DocumentResponse.from(documentService.get(id));
    }

    @GetMapping("/{id}/content")
    public ResponseEntity<Resource> content(@PathVariable String id) {
        Document document = documentService.get(id);
        Path path = documentService.contentPath(id);
        Resource resource = new FileSystemResource(path);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(resolveMediaType(document.mimeType()));
        headers.setContentDisposition(ContentDisposition.attachment()
                .filename(document.originalFilename(), StandardCharsets.UTF_8)
                .build());
        return ResponseEntity.ok().headers(headers).body(resource);
    }

    private MediaType resolveMediaType(String mimeType) {
        try {
            return MediaType.parseMediaType(mimeType);
        } catch (Exception e) {
            return MediaType.APPLICATION_OCTET_STREAM;
        }
    }
}
