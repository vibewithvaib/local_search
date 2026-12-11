package com.example.searchengine.batch;

import java.time.Instant;

/**
 * Status of one file inside an indexing batch.
 *
 * <p>Each file reports its own outcome. A file can be {@code INDEXED} while its batch ends up
 * {@code FAILED}, because the batch status, not the file status, decides search visibility.</p>
 */
public final class FileIndexingState {

    private final String filePath;
    private final String fileName;

    private volatile IndexingStatus status = IndexingStatus.PROCESSING;
    private volatile String message;
    private volatile int wordCount;
    private volatile Long documentId;
    private volatile Instant completedAt;

    public FileIndexingState(String filePath, String fileName) {
        this.filePath = filePath;
        this.fileName = fileName;
    }

    public String getFilePath() {
        return filePath;
    }

    public String getFileName() {
        return fileName;
    }

    public IndexingStatus getStatus() {
        return status;
    }

    public String getMessage() {
        return message;
    }

    public int getWordCount() {
        return wordCount;
    }

    public Long getDocumentId() {
        return documentId;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }

    void markIndexed(int wordCount) {
        this.wordCount = wordCount;
        this.status = IndexingStatus.INDEXED;
        this.completedAt = Instant.now();
    }

    void markFailed(String reason) {
        this.message = reason;
        this.status = IndexingStatus.FAILED;
        this.completedAt = Instant.now();
    }

    void attachDocumentId(Long documentId) {
        this.documentId = documentId;
    }
}
