package com.example.searchengine;

import com.example.searchengine.batch.BatchRegistry;
import com.example.searchengine.batch.IndexingBatch;
import com.example.searchengine.batch.IndexingStatus;
import com.example.searchengine.dto.SearchResponse;
import com.example.searchengine.search.InvertedIndex;
import com.example.searchengine.service.IndexingService;
import com.example.searchengine.service.SearchService;
import com.example.searchengine.support.QueueingExecutor;
import com.example.searchengine.support.TestFiles;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.ActiveProfiles;

import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Search visibility follows the batch, not the individual file: while a batch is PROCESSING its staged
 * documents are invisible, and a batch with a single failing file publishes nothing at all.
 */
@SpringBootTest
@ActiveProfiles("test")
class BatchVisibilityTest {

    @TestConfiguration
    static class ControlledExecutorConfig {
        @Bean(name = "indexingExecutorService")
        QueueingExecutor indexingExecutorService() {
            return new QueueingExecutor();
        }
    }

    @Autowired
    private QueueingExecutor indexingExecutor;

    @Autowired
    private IndexingService indexingService;

    @Autowired
    private SearchService searchService;

    @Autowired
    private BatchRegistry batchRegistry;

    @Autowired
    private InvertedIndex invertedIndex;

    @TempDir
    Path documentsDir;

    @Test
    void documentsOfAProcessingBatchAreNotSearchableUntilTheBatchPublishes() throws IOException {
        Path directory = documentsDir.resolve("good");
        TestFiles.writeTextFile(directory, "a.txt", TestFiles.body("zebrafish", "searchable"));
        TestFiles.writeTextFile(directory, "b.txt", TestFiles.body("zebrafish", "engine"));

        IndexingBatch batch = indexingService.submitDirectory(directory.toString());

        // Tasks are still queued: the batch is PROCESSING and nothing is visible.
        assertThat(batch.getStatus()).isEqualTo(IndexingStatus.PROCESSING);
        assertThat(indexingExecutor.queuedTaskCount()).isEqualTo(2);
        assertThat(invertedIndex.getTotalDocuments()).isZero();
        assertThat(searchService.search("zebrafish", 10).getTotalResults()).isZero();

        assertThat(indexingExecutor.runAllQueued()).isEqualTo(2);
        assertThat(batch.awaitCompletion(5, TimeUnit.SECONDS)).isTrue();
        assertThat(batch.getStatus()).isEqualTo(IndexingStatus.INDEXED);
        assertThat(batchRegistry.isBatchSearchable(batch.getBatchId())).isTrue();

        SearchResponse response = searchService.search("zebrafish", 10);
        assertThat(response.getTotalResults()).isEqualTo(2);
        assertThat(response.getResults()).extracting("documentName").containsExactlyInAnyOrder("a.txt", "b.txt");
    }

    @Test
    void aBatchWithOneFailingFilePublishesNothingAndKeepsOtherBatchesSearchable() throws IOException {
        Path good = documentsDir.resolve("independent-good");
        TestFiles.writeTextFile(good, "kept.txt", TestFiles.body("quokka", "marsupial"));
        IndexingBatch goodBatch = indexingService.submitDirectory(good.toString());
        indexingExecutor.runAllQueued();
        assertThat(goodBatch.awaitCompletion(5, TimeUnit.SECONDS)).isTrue();
        assertThat(goodBatch.getStatus()).isEqualTo(IndexingStatus.INDEXED);
        assertThat(searchService.search("quokka", 10).getTotalResults()).isEqualTo(1);

        Path mixed = documentsDir.resolve("mixed");
        TestFiles.writeTextFile(mixed, "fine.txt", TestFiles.body("narwhal", "arctic"));
        TestFiles.writeEmptyFile(mixed, "broken.txt");

        IndexingBatch mixedBatch = indexingService.submitDirectory(mixed.toString());
        indexingExecutor.runAllQueued();
        assertThat(mixedBatch.awaitCompletion(5, TimeUnit.SECONDS)).isTrue();

        assertThat(mixedBatch.getStatus()).isEqualTo(IndexingStatus.FAILED);
        assertThat(mixedBatch.countFiles(IndexingStatus.INDEXED)).isEqualTo(1);
        assertThat(mixedBatch.countFiles(IndexingStatus.FAILED)).isEqualTo(1);
        assertThat(batchRegistry.isBatchSearchable(mixedBatch.getBatchId())).isFalse();

        // The staged-but-unpublishable file must not be searchable, and the good batch is untouched.
        assertThat(searchService.search("narwhal", 10).getTotalResults()).isZero();
        assertThat(searchService.search("quokka", 10).getTotalResults()).isEqualTo(1);
        assertThat(searchService.search("marsupial", 10).getTotalResults()).isEqualTo(1);

        // Invariant: nothing in the index belongs to a batch that is not INDEXED.
        assertThat(invertedIndex.getAllDocumentIds())
                .isNotEmpty()
                .allMatch(documentId -> batchRegistry.isBatchSearchable(invertedIndex.getBatchId(documentId)));
    }
}
