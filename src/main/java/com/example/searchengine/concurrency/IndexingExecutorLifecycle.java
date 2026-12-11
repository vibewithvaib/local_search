package com.example.searchengine.concurrency;

import com.example.searchengine.batch.BatchRegistry;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Graceful shutdown for the shared indexing executor.
 *
 * <p>On context close: batches that are still in flight are marked FAILED so no client is left polling
 * a batch that can never finish, then the pool stops accepting work, drains its queue for the
 * configured grace period, and only then interrupts whatever is left.</p>
 */
@Component
public class IndexingExecutorLifecycle {

    private static final Logger logger = LoggerFactory.getLogger(IndexingExecutorLifecycle.class);

    private final ExecutorService indexingExecutor;
    private final BatchRegistry batchRegistry;
    private final long shutdownTimeoutSeconds;

    public IndexingExecutorLifecycle(@Qualifier("indexingExecutorService") ExecutorService indexingExecutor,
                                     BatchRegistry batchRegistry,
                                     @Value("${search.index.shutdown-timeout-seconds:30}") long shutdownTimeoutSeconds) {
        this.indexingExecutor = indexingExecutor;
        this.batchRegistry = batchRegistry;
        this.shutdownTimeoutSeconds = shutdownTimeoutSeconds;
    }

    @PreDestroy
    public void shutdown() {
        int abandoned = batchRegistry.failInFlightBatches("Application is shutting down before this batch completed.");
        if (abandoned > 0) {
            logger.warn("Marked {} in-flight batch(es) as FAILED during shutdown", abandoned);
        }

        indexingExecutor.shutdown();
        logger.info("Indexing executor shutdown requested; waiting up to {}s for in-flight tasks", shutdownTimeoutSeconds);
        try {
            if (!indexingExecutor.awaitTermination(shutdownTimeoutSeconds, TimeUnit.SECONDS)) {
                int dropped = indexingExecutor.shutdownNow().size();
                logger.warn("Indexing executor did not drain in {}s; interrupted running tasks and discarded {} queued task(s)",
                        shutdownTimeoutSeconds, dropped);
                indexingExecutor.awaitTermination(5, TimeUnit.SECONDS);
            }
            logger.info("Indexing executor terminated: {}", indexingExecutor.isTerminated());
        } catch (InterruptedException e) {
            indexingExecutor.shutdownNow();
            Thread.currentThread().interrupt();
            logger.warn("Interrupted while waiting for the indexing executor to terminate");
        }
    }
}
