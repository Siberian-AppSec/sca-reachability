package org.cvepath.experiment.modules.integration.search.embedding;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;

public class DeterministicHashEmbeddingModel implements EmbeddingModel {

    public static final int EMBEDDING_DIMENSIONS = 128;

    private static final float TRIGRAM_WEIGHT = 0.5f;

    @Override
    public EmbeddingResponse call(EmbeddingRequest request) {
        List<String> instructions = request.getInstructions();
        List<Embedding> embeddings = new ArrayList<>(instructions.size());
        for (int i = 0; i < instructions.size(); i++) {
            embeddings.add(new Embedding(embedText(instructions.get(i)), i));
        }
        return new EmbeddingResponse(embeddings);
    }

    @Override
    public float[] embed(Document document) {
        return embedText(document.getText());
    }

    @Override
    public int dimensions() {
        return EMBEDDING_DIMENSIONS;
    }

    private float[] embedText(String text) {
        float[] vector = new float[EMBEDDING_DIMENSIONS];
        String normalized = text == null ? "" : text.toLowerCase(Locale.ROOT);
        boolean hasTokens = false;
        for (String token : normalized.split("[^\\p{L}\\p{N}]+")) {
            if (token.isEmpty()) {
                continue;
            }
            hasTokens = true;
            vector[Math.floorMod(fnv1a64(token), EMBEDDING_DIMENSIONS)] += 1.0f;
            for (int i = 0; i + 3 <= token.length(); i++) {
                vector[Math.floorMod(fnv1a64(token.substring(i, i + 3)), EMBEDDING_DIMENSIONS)] += TRIGRAM_WEIGHT;
            }
        }
        if (!hasTokens) {
            vector[Math.floorMod(fnv1a64(normalized), EMBEDDING_DIMENSIONS)] = 1.0f;
        }
        double normSquared = 0.0;
        for (float component : vector) {
            normSquared += component * component;
        }
        double norm = Math.sqrt(normSquared);
        for (int i = 0; i < vector.length; i++) {
            vector[i] = (float) (vector[i] / norm);
        }
        return vector;
    }

    private static long fnv1a64(String value) {
        long hash = 0xcbf29ce484222325L;
        for (int i = 0; i < value.length(); i++) {
            hash ^= value.charAt(i);
            hash *= 0x100000001b3L;
        }
        return hash;
    }
}
