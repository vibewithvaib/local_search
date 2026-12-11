package com.example.searchengine.search;

import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public class CosineSimilarityCalculator {

    /**
     * Cosine similarity between two TF-IDF vectors: (Q . D) / (||Q|| * ||D||).
     *
     * @param queryVector TF-IDF weights of the query
     * @param docVector   TF-IDF weights of the document
     * @return similarity in [0, 1], rounded to 4 decimal places
     */
    public double calculateCosineSimilarity(Map<String, Double> queryVector, Map<String, Double> docVector) {
        if (queryVector == null || docVector == null || queryVector.isEmpty() || docVector.isEmpty()) {
            return 0.0;
        }
        return calculateCosineSimilarity(queryVector, docVector, magnitude(docVector));
    }

    /**
     * Cosine similarity where the document's magnitude is supplied by the caller.
     *
     * <p>Useful when the document vector only holds the query terms (all that the dot product needs)
     * while its full magnitude is computed once from the document's complete term-frequency map and
     * cached per index version.</p>
     */
    public double calculateCosineSimilarity(Map<String, Double> queryVector,
                                            Map<String, Double> docVector,
                                            double documentMagnitude) {
        if (queryVector == null || docVector == null || queryVector.isEmpty() || docVector.isEmpty()) {
            return 0.0;
        }

        double dotProduct = 0.0;
        double queryMagnitudeSq = 0.0;

        for (Map.Entry<String, Double> entry : queryVector.entrySet()) {
            double queryWeight = entry.getValue();
            queryMagnitudeSq += queryWeight * queryWeight;

            Double docWeight = docVector.get(entry.getKey());
            if (docWeight != null) {
                dotProduct += queryWeight * docWeight;
            }
        }

        if (dotProduct == 0.0 || queryMagnitudeSq == 0.0 || documentMagnitude == 0.0) {
            return 0.0;
        }

        double score = dotProduct / (Math.sqrt(queryMagnitudeSq) * documentMagnitude);
        return Math.round(score * 10000.0) / 10000.0;
    }

    private double magnitude(Map<String, Double> vector) {
        double sumOfSquares = 0.0;
        for (Double weight : vector.values()) {
            if (weight != null) {
                sumOfSquares += weight * weight;
            }
        }
        return Math.sqrt(sumOfSquares);
    }
}
