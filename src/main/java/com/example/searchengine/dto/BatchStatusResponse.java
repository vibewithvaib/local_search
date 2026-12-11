package com.example.searchengine.dto;

import com.example.searchengine.batch.IndexingBatch;
import com.example.searchengine.batch.IndexingStatus;

import java.time.Instant;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Status of one indexing batch, including each file's individual outcome.
 */
public class BatchStatusResponse {

    private String batchId;
    private String status;
    private String source;
    private Instant createdAt;
    private Instant completedAt;
    private String message;
    private int totalFiles;
    private int indexedFiles;
    private int failedFiles;
    private int processingFiles;
    private List<FileStatusResponse> files;

    public BatchStatusResponse() {
    }

    public BatchStatusResponse(IndexingBatch batch) {
        this.batchId = batch.getBatchId();
        this.status = batch.getStatus().name();
        this.source = batch.getSource();
        this.createdAt = batch.getCreatedAt();
        this.completedAt = batch.getCompletedAt();
        this.message = batch.getMessage();
        this.totalFiles = batch.getTotalFiles();
        this.indexedFiles = (int) batch.countFiles(IndexingStatus.INDEXED);
        this.failedFiles = (int) batch.countFiles(IndexingStatus.FAILED);
        this.processingFiles = (int) batch.countFiles(IndexingStatus.PROCESSING);
        this.files = batch.getFiles().stream().map(FileStatusResponse::new).collect(Collectors.toList());
    }

    public String getBatchId() {
        return batchId;
    }

    public String getStatus() {
        return status;
    }

    public String getSource() {
        return source;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }

    public String getMessage() {
        return message;
    }

    public int getTotalFiles() {
        return totalFiles;
    }

    public int getIndexedFiles() {
        return indexedFiles;
    }

    public int getFailedFiles() {
        return failedFiles;
    }

    public int getProcessingFiles() {
        return processingFiles;
    }

    public List<FileStatusResponse> getFiles() {
        return files;
    }
}
