package com.example.searchengine.search;

import org.springframework.stereotype.Component;

@Component
public class TfIdfCalculator {

    /**
     * Calculates Term Frequency (TF) of a term in a document.
     * TF = (count of term in document) / (total words in document)
     */
    public double calculateTF(int termFreqInDoc, int totalWordsInDoc) {
        if (totalWordsInDoc == 0) {
            return 0.0;
        }
        return (double) termFreqInDoc / totalWordsInDoc;
    }

    /**
     * Calculates Inverse Document Frequency (IDF) of a term across document collection.
     * Uses smoothed log IDF formula: log(1 + N / (1 + n_t))
     * N = total documents, n_t = documents containing term
     */
    public double calculateIDF(int totalDocuments, int docFreqContainingTerm) {
        if (totalDocuments == 0) {
            return 0.0;
        }
        return Math.log(1.0 + ((double) totalDocuments / (1.0 + docFreqContainingTerm)));
    }

    /**
     * Computes TF-IDF score.
     */
    public double calculateTfIdf(double tf, double idf) {
        return tf * idf;
    }
}
