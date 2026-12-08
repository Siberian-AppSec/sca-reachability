package org.cvepath.experiment.modules.integration.search.api;

import java.util.List;

import org.cvepath.experiment.modules.integration.search.api.dto.SemanticSearchResult;
import org.cvepath.experiment.modules.integration.search.service.DocumentSemanticSearchService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/integrations/semantic-search")
public class SemanticSearchController {

    private final DocumentSemanticSearchService searchService;

    public SemanticSearchController(DocumentSemanticSearchService searchService) {
        this.searchService = searchService;
    }

    @GetMapping
    public List<SemanticSearchResult> search(@RequestParam String query,
            @RequestParam String filterKey,
            @RequestParam String filterValue) {
        if (query == null || query.isBlank()) {
            throw new IllegalArgumentException("query: обязательный параметр поиска");
        }
        if (filterKey == null || filterKey.isBlank()) {
            throw new IllegalArgumentException("filterKey: обязательное поле метаданных для фильтрации");
        }
        if (filterValue == null || filterValue.isBlank()) {
            throw new IllegalArgumentException("filterValue: ожидаемое значение поля метаданных");
        }
        return searchService.search(query, filterKey, filterValue);
    }
}
