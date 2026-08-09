package com.example.searchengine.service;

import com.example.searchengine.dto.SearchResponse;
import com.example.searchengine.dto.SearchResult;
import com.example.searchengine.search.CosineSimilarityCalculator;
import com.example.searchengine.search.InvertedIndex;
import com.example.searchengine.search.TfIdfCalculator;
import com.example.searchengine.search.Tokenizer;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

@Service
public class SearchService {

    private final InvertedIndex invertedIndex;
    private final Tokenizer tokenizer;
    private final TfIdfCalculator tfIdfCalculator;
    private final CosineSimilarityCalculator cosineSimilarityCalculator;

    public SearchService(InvertedIndex invertedIndex,
                         Tokenizer tokenizer,
                         TfIdfCalculator tfIdfCalculator,
                         CosineSimilarityCalculator cosineSimilarityCalculator) {
        this.invertedIndex = invertedIndex;
        this.tokenizer = tokenizer;
        this.tfIdfCalculator = tfIdfCalculator;
        this.cosineSimilarityCalculator = cosineSimilarityCalculator;
    }

    /**
     * Executes TF-IDF & Cosine Similarity search over the inverted index.
     *
     * @param rawQuery Search query string
     * @param limit    Maximum number of ranked results to return
     */
    public SearchResponse search(String rawQuery, int limit) {
        if (rawQuery == null || rawQuery.isBlank()) {
            throw new IllegalArgumentException("Search query cannot be empty or blank.");
        }

        int maxLimit = limit > 0 ? limit : 10;
        List<String> queryTokens = tokenizer.tokenize(rawQuery);

        if (queryTokens.isEmpty()) {
            return new SearchResponse(rawQuery, 0, Collections.emptyList());
        }

        int totalDocs = invertedIndex.getTotalDocuments();
        if (totalDocs == 0) {
            return new SearchResponse(rawQuery, 0, Collections.emptyList());
        }

        // Count query term frequencies
        Map<String, Integer> queryTermCounts = new HashMap<>();
        for (String token : queryTokens) {
            queryTermCounts.put(token, queryTermCounts.getOrDefault(token, 0) + 1);
        }

        // Build query vector and collect candidate document IDs
        Map<String, Double> queryVector = new HashMap<>();
        Set<Long> candidateDocIds = new HashSet<>();

        for (Map.Entry<String, Integer> entry : queryTermCounts.entrySet()) {
            String term = entry.getKey();
            int queryFreq = entry.getValue();

            int docFreq = invertedIndex.getDocFreq(term);
            double tf = tfIdfCalculator.calculateTF(queryFreq, queryTokens.size());
            double idf = tfIdfCalculator.calculateIDF(totalDocs, docFreq);
            double queryTfIdf = tfIdfCalculator.calculateTfIdf(tf, idf);

            queryVector.put(term, queryTfIdf);

            // Add all documents containing this term to candidates
            Map<Long, Integer> postings = invertedIndex.getPostingList(term);
            candidateDocIds.addAll(postings.keySet());
        }

        // Calculate document vectors and cosine similarity for candidates
        List<SearchResult> rankedResults = new ArrayList<>();

        for (Long docId : candidateDocIds) {
            Map<String, Double> docVector = new HashMap<>();
            int totalWordsInDoc = invertedIndex.getDocWordCount(docId);

            for (String term : queryTermCounts.keySet()) {
                Map<Long, Integer> postings = invertedIndex.getPostingList(term);
                int termFreqInDoc = postings.getOrDefault(docId, 0);

                if (termFreqInDoc > 0) {
                    int docFreq = invertedIndex.getDocFreq(term);
                    double tf = tfIdfCalculator.calculateTF(termFreqInDoc, totalWordsInDoc);
                    double idf = tfIdfCalculator.calculateIDF(totalDocs, docFreq);
                    double docTfIdf = tfIdfCalculator.calculateTfIdf(tf, idf);

                    docVector.put(term, docTfIdf);
                }
            }

            double similarityScore = cosineSimilarityCalculator.calculateCosineSimilarity(queryVector, docVector);
            if (similarityScore > 0.0) {
                String docName = invertedIndex.getFileName(docId);
                rankedResults.add(new SearchResult(docId, docName != null ? docName : "doc-" + docId, similarityScore));
            }
        }

        // Sort descending by score using PriorityQueue / collections sort
        Collections.sort(rankedResults);

        List<SearchResult> limitedResults = rankedResults.stream()
                .limit(maxLimit)
                .collect(Collectors.toList());

        return new SearchResponse(rawQuery, limitedResults.size(), limitedResults);
    }
}
