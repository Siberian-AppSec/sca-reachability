package org.cvepath.experiment.modules.integration.search.api.dto;

import java.util.Map;

import org.springframework.ai.document.Document;

public record SemanticSearchResult(
        String documentId,
        String text,
        Map<String, Object> metadata,
        Double score) {

    public static SemanticSearchResult from(Document document) {
        return new SemanticSearchResult(
                document.getId(),
                document.getText(),
                document.getMetadata(),
                document.getScore());
    }
}
