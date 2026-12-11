package com.example.searchengine.service;

import com.example.searchengine.batch.BatchRegistry;
import com.example.searchengine.batch.IndexingBatch;
import com.example.searchengine.batch.IndexingStatus;
import com.example.searchengine.search.InvertedIndex;
import com.example.searchengine.search.Tokenizer;
import com.example.searchengine.support.PartialRejectingExecutor;
import com.example.searchengine.support.TestFiles;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * Rejected tasks must be accounted for, and a batch that loses files to rejection must never publish
 * and must never stay in PROCESSING.
 */
class TaskRejectionTest {

    @TempDir
    Path documentsDir;

    private BatchPublisher batchPublisher;
    private InvertedIndex invertedIndex;
    private BatchRegistry batchRegistry;

    @BeforeEach
    void setUp() {
        batchPublisher = mock(BatchPublisher.class);
        invertedIndex = new InvertedIndex();
        batchRegistry = new BatchRegistry(100);
    }

    private IndexingService serviceWith(ExecutorService executor) {
        return new IndexingService(invertedIndex, new Tokenizer(), batchRegistry, batchPublisher, executor,
                4, documentsDir.toString(), documentsDir.resolve("uploads").toString());
    }

    private void writeFiveDocuments() throws IOException {
        for (int i = 1; i <= 5; i++) {
            TestFiles.writeTextFile(documentsDir, "file" + i + ".txt", TestFiles.body("token" + i, "shared"));
        }
    }

    @Test
    void everyRejectedTaskFailsTheBatchAndLeavesNothingProcessing() throws IOException {
        writeFiveDocuments();

        ExecutorService alwaysRejecting = mock(ExecutorService.class);
        doThrow(new RejectedExecutionException("Task queue is full"))
                .when(alwaysRejecting).execute(any(Runnable.class));

        IndexingBatch batch = serviceWith(alwaysRejecting).submitDirectory(documentsDir.toString());

        assertThat(batch.awaitCompletion(2, TimeUnit.SECONDS)).isTrue();
        assertThat(batch.getStatus()).isEqualTo(IndexingStatus.FAILED);
        assertThat(batch.getFiles()).hasSize(5)
                .allMatch(file -> file.getStatus() == IndexingStatus.FAILED)
                .allMatch(file -> file.getMessage().contains("rejected"));
        assertThat(batch.countFiles(IndexingStatus.PROCESSING)).isZero();
        verify(batchPublisher, never()).publish(anyString(), any());
        assertThat(invertedIndex.getTotalDocuments()).isZero();
    }

    @Test
    void partialRejectionDiscardsTheFilesThatDidIndexSuccessfully() throws IOException {
        writeFiveDocuments();

        // Four files are accepted and staged, the fifth is rejected - exactly the scenario in the spec.
        PartialRejectingExecutor executor = new PartialRejectingExecutor(4);
        IndexingBatch batch = serviceWith(executor).submitDirectory(documentsDir.toString());

        assertThat(batch.awaitCompletion(2, TimeUnit.SECONDS)).isTrue();
        assertThat(batch.getStatus()).isEqualTo(IndexingStatus.FAILED);
        assertThat(batch.countFiles(IndexingStatus.INDEXED)).isEqualTo(4);
        assertThat(batch.countFiles(IndexingStatus.FAILED)).isEqualTo(1);
        assertThat(batch.countFiles(IndexingStatus.PROCESSING)).isZero();

        // Nothing from the batch may be published, and no partial data may reach the index.
        verify(batchPublisher, never()).publish(anyString(), any());
        assertThat(invertedIndex.getTotalDocuments()).isZero();
        assertThat(invertedIndex.getPostingList("shared")).isEmpty();
    }

    @Test
    void executorThatRejectsAfterShutdownStillCompletesTheBatch() throws IOException {
        writeFiveDocuments();

        ExecutorService shutdownExecutor = new AbstractExecutorService() {
            private volatile boolean shutdown;

            @Override
            public void execute(Runnable command) {
                if (shutdown) {
                    throw new RejectedExecutionException("Executor is shut down");
                }
                command.run();
            }

            @Override
            public void shutdown() {
                shutdown = true;
            }

            @Override
            public java.util.List<Runnable> shutdownNow() {
                shutdown = true;
                return java.util.List.of();
            }

            @Override
            public boolean isShutdown() {
                return shutdown;
            }

            @Override
            public boolean isTerminated() {
                return shutdown;
            }

            @Override
            public boolean awaitTermination(long timeout, TimeUnit unit) {
                return shutdown;
            }
        };

        IndexingService service = serviceWith(shutdownExecutor);
        IndexingBatch first = service.submitDirectory(documentsDir.toString());
        assertThat(first.awaitCompletion(2, TimeUnit.SECONDS)).isTrue();
        assertThat(first.getStatus()).isEqualTo(IndexingStatus.INDEXED);

        shutdownExecutor.shutdown();
        IndexingBatch second = service.submitDirectory(documentsDir.toString());

        assertThat(second.awaitCompletion(2, TimeUnit.SECONDS)).isTrue();
        assertThat(second.getStatus()).isEqualTo(IndexingStatus.FAILED);
        assertThat(second.countFiles(IndexingStatus.PROCESSING)).isZero();
    }
}
