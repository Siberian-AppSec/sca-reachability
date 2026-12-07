package org.cvepath.experiment.modules.documents.api;

import org.cvepath.experiment.modules.documents.api.dto.ErrorResponse;
import org.cvepath.experiment.modules.documents.service.DocumentNotFoundException;
import org.cvepath.experiment.modules.documents.service.DocumentStorageException;
import org.cvepath.experiment.modules.integration.domain.DatabaseConnectionCheckException;
import org.cvepath.experiment.modules.integration.tls.domain.TlsLabUnavailableException;
import org.cvepath.experiment.modules.integration.xmss.domain.XmssKeyImportException;
import org.cvepath.experiment.modules.templates.service.TemplateNotFoundException;
import org.cvepath.experiment.modules.templates.service.XsltTransformationException;
import org.cvepath.experiment.modules.validation.InvalidDocumentMetadataException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.thymeleaf.exceptions.TemplateProcessingException;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(DocumentNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleNotFound(DocumentNotFoundException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new ErrorResponse(HttpStatus.NOT_FOUND.value(), e.getMessage()));
    }

    @ExceptionHandler(TemplateNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleTemplateNotFound(TemplateNotFoundException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new ErrorResponse(HttpStatus.NOT_FOUND.value(), e.getMessage()));
    }

    @ExceptionHandler(InvalidDocumentMetadataException.class)
    public ResponseEntity<ErrorResponse> handleInvalidMetadata(InvalidDocumentMetadataException e) {
        return ResponseEntity.badRequest()
                .body(new ErrorResponse(HttpStatus.BAD_REQUEST.value(), e.getMessage()));
    }

    @ExceptionHandler(TemplateProcessingException.class)
    public ResponseEntity<ErrorResponse> handleTemplateProcessing(TemplateProcessingException e) {
        return ResponseEntity.badRequest()
                .body(new ErrorResponse(HttpStatus.BAD_REQUEST.value(),
                        "Ошибка рендеринга шаблона: " + e.getMessage()));
    }

    @ExceptionHandler(XsltTransformationException.class)
    public ResponseEntity<ErrorResponse> handleXsltTransformation(XsltTransformationException e) {
        return ResponseEntity.badRequest()
                .body(new ErrorResponse(HttpStatus.BAD_REQUEST.value(), e.getMessage()));
    }

    @ExceptionHandler({IllegalArgumentException.class,
            HttpMessageNotReadableException.class,
            MissingServletRequestPartException.class,
            MaxUploadSizeExceededException.class})
    public ResponseEntity<ErrorResponse> handleBadRequest(Exception e) {
        return ResponseEntity.badRequest()
                .body(new ErrorResponse(HttpStatus.BAD_REQUEST.value(), e.getMessage()));
    }

    @ExceptionHandler(DocumentStorageException.class)
    public ResponseEntity<ErrorResponse> handleStorage(DocumentStorageException e) {
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(new ErrorResponse(HttpStatus.INTERNAL_SERVER_ERROR.value(), e.getMessage()));
    }

    @ExceptionHandler(DatabaseConnectionCheckException.class)
    public ResponseEntity<ErrorResponse> handleDatabaseConnectionCheck(DatabaseConnectionCheckException e) {
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                .body(new ErrorResponse(HttpStatus.BAD_GATEWAY.value(), e.getMessage()));
    }

    @ExceptionHandler(XmssKeyImportException.class)
    public ResponseEntity<ErrorResponse> handleXmssKeyImport(XmssKeyImportException e) {
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
                .body(new ErrorResponse(HttpStatus.UNPROCESSABLE_ENTITY.value(), e.getMessage()));
    }

    @ExceptionHandler(TlsLabUnavailableException.class)
    public ResponseEntity<ErrorResponse> handleTlsLabUnavailable(TlsLabUnavailableException e) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(new ErrorResponse(HttpStatus.SERVICE_UNAVAILABLE.value(), e.getMessage()));
    }
}
