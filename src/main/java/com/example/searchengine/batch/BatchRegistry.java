package com.example.searchengine.batch;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Application-scoped store of indexing batches.
 *
 * <p>One registry exists for the lifetime of the Spring context. It is the single source of truth for
 * batch status, and therefore for whether a document may appear in search results.</p>
 */
@Component
public class BatchRegistry {

    private static final Logger logger = LoggerFactory.getLogger(BatchRegistry.class);

    private final Map<String, IndexingBatch> batches = new ConcurrentHashMap<>();
    private final int maxRetainedBatches;

    public BatchRegistry(@Value("${search.index.max-retained-batches:100}") int maxRetainedBatches) {
        this.maxRetainedBatches = Math.max(10, maxRetainedBatches);
    }

    public void register(IndexingBatch batch) {
        batches.put(batch.getBatchId(), batch);
        evictOldCompletedBatches();
    }

    public Optional<IndexingBatch> find(String batchId) {
        return Optional.ofNullable(batches.get(batchId));
    }

    public List<IndexingBatch> findAll() {
        return batches.values().stream()
                .sorted(Comparator.comparing(IndexingBatch::getCreatedAt).reversed())
                .collect(Collectors.toList());
    }

    /**
     * Search visibility rule: a batch's documents are searchable only when the batch finished as INDEXED.
     */
    public boolean isBatchSearchable(String batchId) {
        if (batchId == null) {
            return false;
        }
        IndexingBatch batch = batches.get(batchId);
        return batch != null && batch.getStatus() == IndexingStatus.INDEXED;
    }

    /**
     * Fails every batch that has not reached a terminal state. Used on shutdown so that no client is
     * left polling a batch that will never finish.
     */
    public int failInFlightBatches(String reason) {
        int failed = 0;
        for (IndexingBatch batch : batches.values()) {
            if (!batch.isTerminal()) {
                batch.markFailed(reason);
                failed++;
            }
        }
        return failed;
    }

    /**
     * Keeps memory bounded: once the registry is over its limit, the oldest completed batches are dropped.
     * In-flight batches are never evicted.
     */
    private void evictOldCompletedBatches() {
        if (batches.size() <= maxRetainedBatches) {
            return;
        }
        List<IndexingBatch> completed = batches.values().stream()
                .filter(IndexingBatch::isTerminal)
                .sorted(Comparator.comparing(IndexingBatch::getCreatedAt))
                .collect(Collectors.toList());
        int toRemove = batches.size() - maxRetainedBatches;
        for (int i = 0; i < Math.min(toRemove, completed.size()); i++) {
            batches.remove(completed.get(i).getBatchId());
            logger.debug("Evicted completed batch {} from registry", completed.get(i).getBatchId());
        }
    }
}
