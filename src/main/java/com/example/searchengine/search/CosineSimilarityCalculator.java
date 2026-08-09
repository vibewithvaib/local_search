package com.example.searchengine.search;

import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public class CosineSimilarityCalculator {

    /**
     * Calculates Cosine Similarity / TF-IDF Vector Relevance Score between Query vector and Document vector.
     * Score = (Q · D) / ||Q||
     *
     * @param queryVector Map of term -> TF-IDF score for query
     * @param docVector   Map of term -> TF-IDF score for document
     * @return relevance score rounded to 4 decimal places
     */
    public double calculateCosineSimilarity(Map<String, Double> queryVector, Map<String, Double> docVector) {
        if (queryVector == null || docVector == null || queryVector.isEmpty() || docVector.isEmpty()) {
            return 0.0;
        }

        double dotProduct = 0.0;
        double queryMagnitudeSq = 0.0;

        for (Map.Entry<String, Double> entry : queryVector.entrySet()) {
            String term = entry.getKey();
            double queryWeight = entry.getValue();
            queryMagnitudeSq += queryWeight * queryWeight;

            Double docWeight = docVector.get(term);
            if (docWeight != null) {
                dotProduct += queryWeight * docWeight;
            }
        }

        if (queryMagnitudeSq == 0.0 || dotProduct == 0.0) {
            return 0.0;
        }

        double queryMagnitude = Math.sqrt(queryMagnitudeSq);
        double score = dotProduct / queryMagnitude;

        // Round to 4 decimal places for clean score output
        return Math.round(score * 10000.0) / 10000.0;
    }
}
