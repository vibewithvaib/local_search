package com.example.searchengine.dto;

import com.example.searchengine.batch.FileIndexingState;

import java.time.Instant;

/**
 * Per-file indexing status returned to API clients.
 */
public class FileStatusResponse {

    private String fileName;
    private String filePath;
    private String status;
    private int wordCount;
    private Long documentId;
    private String message;
    private Instant completedAt;

    public FileStatusResponse() {
    }

    public FileStatusResponse(FileIndexingState state) {
        this.fileName = state.getFileName();
        this.filePath = state.getFilePath();
        this.status = state.getStatus().name();
        this.wordCount = state.getWordCount();
        this.documentId = state.getDocumentId();
        this.message = state.getMessage();
        this.completedAt = state.getCompletedAt();
    }

    public String getFileName() {
        return fileName;
    }

    public String getFilePath() {
        return filePath;
    }

    public String getStatus() {
        return status;
    }

    public int getWordCount() {
        return wordCount;
    }

    public Long getDocumentId() {
        return documentId;
    }

    public String getMessage() {
        return message;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }
}
