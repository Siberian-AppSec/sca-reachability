package org.cvepath.experiment.modules.integration.search.service;

import java.util.List;

import org.cvepath.experiment.modules.integration.search.api.dto.SemanticSearchResult;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.stereotype.Service;

@Service
public class DocumentSemanticSearchService {

    private static final int TOP_K = 10;

    private final SimpleVectorStore vectorStore;

    public DocumentSemanticSearchService(SimpleVectorStore vectorStore) {
        this.vectorStore = vectorStore;
    }

    public List<SemanticSearchResult> search(String query, String filterKey, String filterValue) {
        FilterExpressionBuilder builder = new FilterExpressionBuilder();
        Filter.Expression filter = builder
                .eq(filterKey, filterValue)
                .build();

        List<Document> documents = vectorStore.similaritySearch(SearchRequest.builder()
                .query(query)
                .topK(TOP_K)
                .filterExpression(filter)
                .build());

        return documents.stream()
                .map(SemanticSearchResult::from)
                .toList();
    }
}
