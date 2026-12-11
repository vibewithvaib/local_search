package com.example.searchengine.dto;

import com.example.searchengine.batch.IndexingBatch;

import java.util.List;
import java.util.stream.Collectors;

/**
 * Acknowledgement of an indexing submission.
 *
 * <p>Indexing is asynchronous, so this is returned with {@code 202 Accepted} while the batch is still
 * PROCESSING. Poll {@code GET /api/index/batches/{batchId}} for progress and the final outcome.</p>
 */
public class IndexingResponse {

    private String message;
    private String batchId;
    private String batchStatus;
    private int documentsIndexed;
    private int totalWordCount;
    private long timeTakenMs;
    private int threadPoolSize;
    private List<FileStatusResponse> files;

    public IndexingResponse() {
    }

    public IndexingResponse(String message, int documentsIndexed, int totalWordCount, long timeTakenMs, int threadPoolSize) {
        this.message = message;
        this.documentsIndexed = documentsIndexed;
        this.totalWordCount = totalWordCount;
        this.timeTakenMs = timeTakenMs;
        this.threadPoolSize = threadPoolSize;
    }

    public IndexingResponse(String message, String batchId, String batchStatus, int documentsSubmitted,
                            long submissionTimeMs, int threadPoolSize, List<FileStatusResponse> files) {
        this.message = message;
        this.batchId = batchId;
        this.batchStatus = batchStatus;
        this.documentsIndexed = documentsSubmitted;
        this.totalWordCount = 0;
        this.timeTakenMs = submissionTimeMs;
        this.threadPoolSize = threadPoolSize;
        this.files = files;
    }

    public static IndexingResponse fromBatch(IndexingBatch batch, long submissionTimeMs, int threadPoolSize) {
        List<FileStatusResponse> fileStatuses = batch.getFiles().stream()
                .map(FileStatusResponse::new)
                .collect(Collectors.toList());
        return new IndexingResponse(
                "Indexing initiated for " + batch.getTotalFiles() + " file(s).",
                batch.getBatchId(),
                batch.getStatus().name(),
                batch.getTotalFiles(),
                submissionTimeMs,
                threadPoolSize,
                fileStatuses
        );
    }

    public String getMessage() {
        return message;
    }

    public String getBatchId() {
        return batchId;
    }

    public String getBatchStatus() {
        return batchStatus;
    }

    public int getDocumentsIndexed() {
        return documentsIndexed;
    }

    public int getTotalWordCount() {
        return totalWordCount;
    }

    public long getTimeTakenMs() {
        return timeTakenMs;
    }

    public int getThreadPoolSize() {
        return threadPoolSize;
    }

    public List<FileStatusResponse> getFiles() {
        return files;
    }
}
