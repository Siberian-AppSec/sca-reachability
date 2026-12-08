package org.cvepath.experiment.modules.integration.search.config;

import org.cvepath.experiment.modules.integration.search.embedding.DeterministicHashEmbeddingModel;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class SemanticSearchConfig {

    @Bean
    public DeterministicHashEmbeddingModel documentCatalogEmbeddingModel() {
        return new DeterministicHashEmbeddingModel();
    }

    @Bean
    public SimpleVectorStore documentCatalogVectorStore(EmbeddingModel embeddingModel) {
        return SimpleVectorStore.builder(embeddingModel).build();
    }
}
