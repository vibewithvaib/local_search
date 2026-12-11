package com.example.searchengine.batch;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A staged document that has been persisted and is ready to enter the searchable inverted index.
 * Carries the database id assigned at publish time.
 */
public final class PublishedDocument {

    private final Long documentId;
    private final String batchId;
    private final String fileName;
    private final int wordCount;
    private final Map<String, Integer> termFrequencies;

    public PublishedDocument(Long documentId,
                             String batchId,
                             String fileName,
                             int wordCount,
                             Map<String, Integer> termFrequencies) {
        this.documentId = documentId;
        this.batchId = batchId;
        this.fileName = fileName;
        this.wordCount = wordCount;
        this.termFrequencies = Collections.unmodifiableMap(new LinkedHashMap<>(termFrequencies));
    }

    public Long getDocumentId() {
        return documentId;
    }

    public String getBatchId() {
        return batchId;
    }

    public String getFileName() {
        return fileName;
    }

    public int getWordCount() {
        return wordCount;
    }

    public Map<String, Integer> getTermFrequencies() {
        return termFrequencies;
    }
}
