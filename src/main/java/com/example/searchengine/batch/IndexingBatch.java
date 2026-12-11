package com.example.searchengine.batch;

import java.io.File;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

/**
 * One indexing request: a set of files that must succeed or fail together.
 *
 * <p>The batch is the unit of search visibility. It becomes {@code INDEXED} only when every file in it
 * indexed successfully and its staged data has been published; any failure makes the whole batch
 * {@code FAILED} and the staged data is discarded.</p>
 *
 * <p>Completion accounting is based on {@link #fileCompleted()}, which every submitted file calls
 * exactly once - including files whose task was rejected by the executor or whose task was
 * interrupted. That is what keeps a batch from being stuck in {@code PROCESSING}.</p>
 */
public final class IndexingBatch {

    /** Called once, by the worker that finishes the last file of the batch. */
    @FunctionalInterface
    public interface CompletionHandler {
        void onBatchCompleted(IndexingBatch batch);
    }

    private final String batchId;
    private final String source;
    private final Instant createdAt;
    private final CompletionHandler completionHandler;

    private final Map<String, FileIndexingState> files = new ConcurrentHashMap<>();
    private final Map<String, StagedDocument> stagedDocuments = new ConcurrentHashMap<>();
    private final AtomicInteger pendingFiles;
    private final AtomicBoolean finalized = new AtomicBoolean(false);
    private final CountDownLatch completionLatch = new CountDownLatch(1);

    private volatile IndexingStatus status = IndexingStatus.PROCESSING;
    private volatile String message;
    private volatile Instant completedAt;

    public IndexingBatch(String batchId, String source, List<File> batchFiles, CompletionHandler completionHandler) {
        this.batchId = batchId;
        this.source = source;
        this.createdAt = Instant.now();
        this.completionHandler = completionHandler;
        this.pendingFiles = new AtomicInteger(batchFiles.size());
        for (File file : batchFiles) {
            FileIndexingState state = new FileIndexingState(file.getAbsolutePath(), file.getName());
            files.put(state.getFilePath(), state);
        }
    }

    public String getBatchId() {
        return batchId;
    }

    public String getSource() {
        return source;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public IndexingStatus getStatus() {
        return status;
    }

    public String getMessage() {
        return message;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }

    public int getTotalFiles() {
        return files.size();
    }

    public Collection<FileIndexingState> getFiles() {
        return files.values().stream()
                .sorted((a, b) -> a.getFileName().compareToIgnoreCase(b.getFileName()))
                .collect(Collectors.toList());
    }

    public FileIndexingState getFile(String filePath) {
        return files.get(filePath);
    }

    public long countFiles(IndexingStatus wanted) {
        return files.values().stream().filter(f -> f.getStatus() == wanted).count();
    }

    public Collection<StagedDocument> getStagedDocuments() {
        return stagedDocuments.values();
    }

    public boolean hasDuplicateFileNames() {
        return stagedDocuments.values().stream()
                .collect(Collectors.groupingBy(StagedDocument::getFileName, Collectors.counting()))
                .values().stream().anyMatch(count -> count > 1);
    }

    public boolean isTerminal() {
        return status.isTerminal();
    }

    public void markFileIndexed(String filePath, int wordCount) {
        FileIndexingState state = files.get(filePath);
        if (state != null) {
            state.markIndexed(wordCount);
        }
    }

    public void markFileFailed(String filePath, String reason) {
        FileIndexingState state = files.get(filePath);
        if (state != null) {
            state.markFailed(reason);
        }
    }

    public void stage(StagedDocument document) {
        stagedDocuments.put(document.getFilePath(), document);
    }

    void clearStagedDocuments() {
        stagedDocuments.clear();
    }

    /**
     * Signals that one submitted file has reached a terminal state. The last caller triggers
     * finalisation exactly once.
     */
    public void fileCompleted() {
        int remaining = pendingFiles.decrementAndGet();
        if (remaining <= 0) {
            finalizeBatch();
        }
    }

    private void finalizeBatch() {
        if (!finalized.compareAndSet(false, true)) {
            return;
        }
        synchronized (this) {
            if (status.isTerminal()) {
                // Already failed, for example by an application shutdown. Never publish.
                completionLatch.countDown();
                return;
            }
            try {
                completionHandler.onBatchCompleted(this);
            } catch (RuntimeException e) {
                markFailed("Batch finalisation failed: " + describe(e));
            } finally {
                clearStagedDocuments();
                completionLatch.countDown();
            }
        }
    }

    /**
     * Marks the batch INDEXED and attaches the persisted document ids to their files.
     * Must only be called from the completion handler, after publication succeeded.
     */
    public synchronized void markIndexed(List<PublishedDocument> published) {
        if (status.isTerminal()) {
            return;
        }
        for (PublishedDocument document : published) {
            files.values().stream()
                    .filter(f -> f.getFileName().equals(document.getFileName()))
                    .findFirst()
                    .ifPresent(f -> f.attachDocumentId(document.getDocumentId()));
        }
        this.status = IndexingStatus.INDEXED;
        this.completedAt = Instant.now();
        this.message = "All " + files.size() + " file(s) indexed successfully.";
    }

    /** Marks the batch FAILED. No-op once the batch has a terminal status. */
    public synchronized void markFailed(String reason) {
        if (status.isTerminal()) {
            return;
        }
        this.status = IndexingStatus.FAILED;
        this.message = reason;
        this.completedAt = Instant.now();
        this.stagedDocuments.clear();
    }

    public boolean awaitCompletion(long timeout, TimeUnit unit) {
        try {
            return completionLatch.await(timeout, unit);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    public String describeFailure() {
        return files.values().stream()
                .filter(f -> f.getStatus() == IndexingStatus.FAILED)
                .map(f -> f.getFileName() + ": " + f.getMessage())
                .collect(Collectors.joining("; "));
    }

    private static String describe(Throwable throwable) {
        String detail = throwable.getMessage();
        return detail == null || detail.isBlank() ? throwable.getClass().getSimpleName() : detail;
    }
}
