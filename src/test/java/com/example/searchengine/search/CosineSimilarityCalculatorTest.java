package com.example.searchengine.search;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class CosineSimilarityCalculatorTest {

    private final CosineSimilarityCalculator calculator = new CosineSimilarityCalculator();

    @Test
    void identicalVectorsScoreOne() {
        Map<String, Double> vector = Map.of("redis", 0.5, "cache", 0.25);
        assertThat(calculator.calculateCosineSimilarity(vector, vector)).isEqualTo(1.0);
    }

    @Test
    void orthogonalVectorsScoreZero() {
        assertThat(calculator.calculateCosineSimilarity(
                Map.of("redis", 1.0),
                Map.of("python", 1.0))).isZero();
    }

    @Test
    void documentLengthIsNormalisedOut() {
        // Same orientation, different magnitude: cosine must not reward the longer document.
        double shortDoc = calculator.calculateCosineSimilarity(Map.of("redis", 0.4), Map.of("redis", 0.4));
        double longDoc = calculator.calculateCosineSimilarity(Map.of("redis", 0.4), Map.of("redis", 0.8));
        assertThat(shortDoc).isEqualTo(1.0);
        assertThat(longDoc).isEqualTo(1.0);
    }

    @Test
    void suppliedDocumentMagnitudeIsUsed() {
        double score = calculator.calculateCosineSimilarity(Map.of("redis", 1.0), Map.of("redis", 1.0), 2.0);
        assertThat(score).isEqualTo(0.5);
    }

    @Test
    void emptyInputsScoreZero() {
        assertThat(calculator.calculateCosineSimilarity(Map.of(), Map.of("redis", 1.0))).isZero();
        assertThat(calculator.calculateCosineSimilarity(Map.of("redis", 1.0), Map.of())).isZero();
    }
}
