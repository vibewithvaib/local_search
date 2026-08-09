package com.example.searchengine.search;

import org.springframework.stereotype.Component;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe Inverted Index implementation using ConcurrentHashMap.
 * Supports concurrent updates from multiple worker threads without global locking.
 */
@Component
public class InvertedIndex {

    // Main inverted index mapping: term -> (docId -> termFrequency)
    private final ConcurrentHashMap<String, ConcurrentHashMap<Long, Integer>> index = new ConcurrentHashMap<>();

    // Map storing total word count for each document: docId -> wordCount
    private final ConcurrentHashMap<Long, Integer> docWordCounts = new ConcurrentHashMap<>();

    // Map storing document file name for each document ID: docId -> fileName
    private final ConcurrentHashMap<Long, String> docIdToFileName = new ConcurrentHashMap<>();

    /**
     * Adds or updates a document in the inverted index safely across worker threads.
     *
     * @param docId           Database Document ID
     * @param fileName        File name of document
     * @param termFrequencies Map of token -> term frequency in document
     * @param totalWordCount  Total words in document after tokenization
     */
    public void addDocument(Long docId, String fileName, Map<String, Integer> termFrequencies, int totalWordCount) {
        docWordCounts.put(docId, totalWordCount);
        docIdToFileName.put(docId, fileName);

        for (Map.Entry<String, Integer> entry : termFrequencies.entrySet()) {
            String term = entry.getKey();
            Integer count = entry.getValue();

            // Thread-safe map insertion using computeIfAbsent
            index.computeIfAbsent(term, k -> new ConcurrentHashMap<>())
                 .put(docId, count);
        }
    }

    /**
     * Removes a document from the inverted index and cleans up postings.
     *
     * @param docId Document ID to remove
     */
    public void removeDocument(Long docId) {
        docWordCounts.remove(docId);
        docIdToFileName.remove(docId);

        // Iterate over index entries and remove posting entries for docId
        for (Iterator<Map.Entry<String, ConcurrentHashMap<Long, Integer>>> it = index.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<String, ConcurrentHashMap<Long, Integer>> entry = it.next();
            ConcurrentHashMap<Long, Integer> postings = entry.getValue();
            postings.remove(docId);
            if (postings.isEmpty()) {
                it.remove();
            }
        }
    }

    /**
     * Retrieves posting map (docId -> termFrequency) for a given term.
     */
    public Map<Long, Integer> getPostingList(String term) {
        ConcurrentHashMap<Long, Integer> postings = index.get(term);
        if (postings == null) {
            return Collections.emptyMap();
        }
        return Collections.unmodifiableMap(postings);
    }

    /**
     * Returns the number of documents containing the term (Document Frequency).
     */
    public int getDocFreq(String term) {
        ConcurrentHashMap<Long, Integer> postings = index.get(term);
        return postings != null ? postings.size() : 0;
    }

    /**
     * Returns total number of indexed documents.
     */
    public int getTotalDocuments() {
        return docWordCounts.size();
    }

    /**
     * Returns total word count for a document.
     */
    public int getDocWordCount(Long docId) {
        return docWordCounts.getOrDefault(docId, 0);
    }

    /**
     * Returns file name for a document ID.
     */
    public String getFileName(Long docId) {
        return docIdToFileName.get(docId);
    }

    /**
     * Returns set of all document IDs currently indexed.
     */
    public Set<Long> getAllDocIds() {
        return Collections.unmodifiableSet(docWordCounts.keySet());
    }

    /**
     * Clears all in-memory inverted index data structures.
     */
    public void clear() {
        index.clear();
        docWordCounts.clear();
        docIdToFileName.clear();
    }
}
