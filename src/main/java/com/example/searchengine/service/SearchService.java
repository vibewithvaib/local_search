package com.example.searchengine.service;

import com.example.searchengine.batch.BatchRegistry;
import com.example.searchengine.dto.SearchResponse;
import com.example.searchengine.dto.SearchResult;
import com.example.searchengine.search.CosineSimilarityCalculator;
import com.example.searchengine.search.InvertedIndex;
import com.example.searchengine.search.Posting;
import com.example.searchengine.search.TfIdfCalculator;
import com.example.searchengine.search.Tokenizer;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * TF-IDF + cosine similarity search over the shared inverted index.
 *
 * <p>Read-only with respect to the index: no locks, no mutation. Any number of searches can run
 * concurrently with indexing. Only documents whose batch finished as INDEXED are ever scored.</p>
 */
@Service
public class SearchService {

    private static final int DEFAULT_LIMIT = 10;
    private static final int NORM_CACHE_LIMIT = 10_000;

    private final InvertedIndex invertedIndex;
    private final Tokenizer tokenizer;
    private final TfIdfCalculator tfIdfCalculator;
    private final CosineSimilarityCalculator cosineSimilarityCalculator;
    private final BatchRegistry batchRegistry;

    /** Cached document vector magnitudes, invalidated by the index version. */
    private final Map<Long, CachedMagnitude> documentMagnitudes = new ConcurrentHashMap<>();

    public SearchService(InvertedIndex invertedIndex,
                         Tokenizer tokenizer,
                         TfIdfCalculator tfIdfCalculator,
                         CosineSimilarityCalculator cosineSimilarityCalculator,
                         BatchRegistry batchRegistry) {
        this.invertedIndex = invertedIndex;
        this.tokenizer = tokenizer;
        this.tfIdfCalculator = tfIdfCalculator;
        this.cosineSimilarityCalculator = cosineSimilarityCalculator;
        this.batchRegistry = batchRegistry;
    }

    public SearchResponse search(String rawQuery, int limit) {
        if (rawQuery == null || rawQuery.isBlank()) {
            throw new IllegalArgumentException("Search query cannot be empty or blank.");
        }

        int maxResults = limit > 0 ? limit : DEFAULT_LIMIT;
        List<String> queryTokens = tokenizer.tokenize(rawQuery);
        if (queryTokens.isEmpty()) {
            return new SearchResponse(rawQuery, 0, Collections.emptyList());
        }

        int totalDocuments = invertedIndex.getTotalDocuments();
        if (totalDocuments == 0) {
            return new SearchResponse(rawQuery, 0, Collections.emptyList());
        }

        Map<String, Integer> queryTermCounts = new LinkedHashMap<>();
        for (String token : queryTokens) {
            queryTermCounts.merge(token, 1, Integer::sum);
        }

        Map<String, Double> queryVector = new HashMap<>();
        Set<Long> candidateDocumentIds = new HashSet<>();

        for (Map.Entry<String, Integer> entry : queryTermCounts.entrySet()) {
            String term = entry.getKey();
            double tf = tfIdfCalculator.calculateTF(entry.getValue(), queryTokens.size());
            double idf = tfIdfCalculator.calculateIDF(totalDocuments, invertedIndex.getDocumentFrequency(term));
            queryVector.put(term, tfIdfCalculator.calculateTfIdf(tf, idf));

            for (Posting posting : invertedIndex.getPostingList(term)) {
                candidateDocumentIds.add(posting.getDocumentId());
            }
        }

        long indexVersion = invertedIndex.getVersion();
        List<SearchResult> rankedResults = new ArrayList<>();

        for (Long documentId : candidateDocumentIds) {
            // Batch-level visibility: PROCESSING and FAILED batches are never searchable.
            if (!batchRegistry.isBatchSearchable(invertedIndex.getBatchId(documentId))) {
                continue;
            }
            int wordCount = invertedIndex.getDocumentWordCount(documentId);
            if (wordCount <= 0) {
                continue;
            }

            Map<String, Integer> termFrequencies = invertedIndex.getTermFrequencies(documentId);
            Map<String, Double> documentVector = new HashMap<>();
            for (String term : queryTermCounts.keySet()) {
                Integer termFrequencyInDocument = termFrequencies.get(term);
                if (termFrequencyInDocument == null || termFrequencyInDocument <= 0) {
                    continue;
                }
                double tf = tfIdfCalculator.calculateTF(termFrequencyInDocument, wordCount);
                double idf = tfIdfCalculator.calculateIDF(totalDocuments, invertedIndex.getDocumentFrequency(term));
                documentVector.put(term, tfIdfCalculator.calculateTfIdf(tf, idf));
            }
            if (documentVector.isEmpty()) {
                continue;
            }

            double documentMagnitude = documentMagnitude(documentId, totalDocuments, indexVersion);
            double score = cosineSimilarityCalculator.calculateCosineSimilarity(queryVector, documentVector, documentMagnitude);
            if (score <= 0.0) {
                continue;
            }

            String fileName = invertedIndex.getFileName(documentId);
            rankedResults.add(new SearchResult(documentId, fileName != null ? fileName : "doc-" + documentId, score));
        }

        Collections.sort(rankedResults);
        List<SearchResult> limitedResults = rankedResults.size() > maxResults
                ? new ArrayList<>(rankedResults.subList(0, maxResults))
                : rankedResults;

        return new SearchResponse(rawQuery, limitedResults.size(), limitedResults);
    }

    /**
     * Full TF-IDF magnitude of a document, cached per index version because a publication changes both
     * the document set and every IDF weight.
     */
    private double documentMagnitude(Long documentId, int totalDocuments, long indexVersion) {
        CachedMagnitude cached = documentMagnitudes.get(documentId);
        if (cached != null && cached.version == indexVersion) {
            return cached.magnitude;
        }

        int wordCount = invertedIndex.getDocumentWordCount(documentId);
        double sumOfSquares = 0.0;
        for (Map.Entry<String, Integer> entry : invertedIndex.getTermFrequencies(documentId).entrySet()) {
            double tf = tfIdfCalculator.calculateTF(entry.getValue(), wordCount);
            double idf = tfIdfCalculator.calculateIDF(totalDocuments, invertedIndex.getDocumentFrequency(entry.getKey()));
            double weight = tfIdfCalculator.calculateTfIdf(tf, idf);
            sumOfSquares += weight * weight;
        }
        double magnitude = Math.sqrt(sumOfSquares);

        if (documentMagnitudes.size() > NORM_CACHE_LIMIT) {
            documentMagnitudes.clear();
        }
        documentMagnitudes.put(documentId, new CachedMagnitude(indexVersion, magnitude));
        return magnitude;
    }

    private static final class CachedMagnitude {
        private final long version;
        private final double magnitude;

        private CachedMagnitude(long version, double magnitude) {
            this.version = version;
            this.magnitude = magnitude;
        }
    }
}
