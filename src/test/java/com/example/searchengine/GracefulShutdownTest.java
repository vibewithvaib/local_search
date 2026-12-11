package com.example.searchengine;

import com.example.searchengine.batch.BatchRegistry;
import com.example.searchengine.batch.IndexingBatch;
import com.example.searchengine.batch.IndexingStatus;
import com.example.searchengine.concurrency.IndexingExecutorLifecycle;
import com.example.searchengine.service.IndexingService;
import com.example.searchengine.support.TestFiles;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Shutdown must stop the shared pool, drain what it accepted, and never leave a batch in PROCESSING.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("test")
class GracefulShutdownTest {

    @Autowired
    private IndexingService indexingService;

    @Autowired
    private BatchRegistry batchRegistry;

    @Autowired
    private IndexingExecutorLifecycle indexingExecutorLifecycle;

    @Autowired
    @Qualifier("indexingExecutorService")
    private ExecutorService indexingExecutor;

    @TempDir
    Path documentsDir;

    @Test
    void shutdownDrainsTheExecutorAndFailsInFlightBatches() throws IOException, InterruptedException {
        Path directory = documentsDir.resolve("bulk");
        for (int i = 1; i <= 12; i++) {
            TestFiles.writeTextFile(directory, "doc-" + i + ".txt", TestFiles.body("shutdown", "token" + i));
        }

        List<IndexingBatch> batches = new ArrayList<>();
        for (int request = 0; request < 3; request++) {
            batches.add(indexingService.submitDirectory(directory.toString()));
        }

        indexingExecutorLifecycle.shutdown();

        assertThat(indexingExecutor.isShutdown()).isTrue();
        assertThat(indexingExecutor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        assertThat(indexingExecutor.isTerminated()).isTrue();

        for (IndexingBatch batch : batches) {
            assertThat(batch.getStatus()).isNotEqualTo(IndexingStatus.PROCESSING);
        }
        assertThat(batchRegistry.findAll())
                .allMatch(batch -> batch.getStatus() != IndexingStatus.PROCESSING);

        // After shutdown every task is rejected, but the batch still reaches a terminal state.
        IndexingBatch afterShutdown = indexingService.submitDirectory(directory.toString());
        assertThat(afterShutdown.awaitCompletion(5, TimeUnit.SECONDS)).isTrue();
        assertThat(afterShutdown.getStatus()).isEqualTo(IndexingStatus.FAILED);
        assertThat(afterShutdown.countFiles(IndexingStatus.PROCESSING)).isZero();
    }
}
