package com.example.searchengine.batch;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Per-file indexing result produced by a worker thread before anything is published.
 *
 * <p>Staged data is held by the batch only. It reaches the shared inverted index and the document
 * metadata store in one step, and only when every file in the batch succeeded.</p>
 */
public final class StagedDocument {

    private final String filePath;
    private final String fileName;
    private final long fileSize;
    private final int wordCount;
    private final Map<String, Integer> termFrequencies;

    public StagedDocument(String filePath,
                          String fileName,
                          long fileSize,
                          int wordCount,
                          Map<String, Integer> termFrequencies) {
        this.filePath = filePath;
        this.fileName = fileName;
        this.fileSize = fileSize;
        this.wordCount = wordCount;
        this.termFrequencies = Collections.unmodifiableMap(new LinkedHashMap<>(termFrequencies));
    }

    public String getFilePath() {
        return filePath;
    }

    public String getFileName() {
        return fileName;
    }

    public long getFileSize() {
        return fileSize;
    }

    public int getWordCount() {
        return wordCount;
    }

    public Map<String, Integer> getTermFrequencies() {
        return termFrequencies;
    }
}
