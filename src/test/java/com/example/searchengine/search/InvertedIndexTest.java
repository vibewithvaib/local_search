package com.example.searchengine.search;

import com.example.searchengine.batch.PublishedDocument;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class InvertedIndexTest {

    private static PublishedDocument document(long id, String fileName, String batchId, Map<String, Integer> terms) {
        int wordCount = terms.values().stream().mapToInt(Integer::intValue).sum();
        return new PublishedDocument(id, batchId, fileName, wordCount, terms);
    }

    private static Map<String, Integer> terms(Object... pairs) {
        Map<String, Integer> map = new HashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            map.put((String) pairs[i], (Integer) pairs[i + 1]);
        }
        return map;
    }

    @Test
    void publishesPostingsAndDocumentStatistics() {
        InvertedIndex index = new InvertedIndex();
        index.publishDocuments(List.of(
                document(1L, "a.txt", "batch-1", terms("redis", 3, "cache", 2)),
                document(2L, "b.txt", "batch-1", terms("redis", 1, "java", 4))
        ));

        assertThat(index.getTotalDocuments()).isEqualTo(2);
        assertThat(index.getDocumentFrequency("redis")).isEqualTo(2);
        assertThat(index.getDocumentFrequency("java")).isEqualTo(1);
        assertThat(index.getDocumentFrequency("missing")).isZero();
        assertThat(index.getPostingList("redis")).hasSize(2);
        assertThat(index.getFileName(2L)).isEqualTo("b.txt");
        assertThat(index.getBatchId(1L)).isEqualTo("batch-1");
        assertThat(index.getDocumentWordCount(1L)).isEqualTo(5);
        assertThat(index.getTermFrequencies(1L)).containsEntry("redis", 3);
    }

    @Test
    void republishingTheSameFileReplacesPostingsWithoutDuplicates() {
        InvertedIndex index = new InvertedIndex();
        index.publishDocuments(List.of(document(1L, "a.txt", "batch-1", terms("redis", 3))));
        index.publishDocuments(List.of(document(1L, "a.txt", "batch-2", terms("redis", 7))));

        assertThat(index.getTotalDocuments()).isEqualTo(1);
        assertThat(index.getPostingList("redis")).hasSize(1);
        assertThat(index.getPostingList("redis").get(0).getTermFrequency()).isEqualTo(7);
        assertThat(index.getBatchId(1L)).isEqualTo("batch-2");
    }

    @Test
    void republishingTheSameFileUnderANewIdRemovesTheOldPostings() {
        InvertedIndex index = new InvertedIndex();
        index.publishDocuments(List.of(document(1L, "a.txt", "batch-1", terms("redis", 3))));
        index.publishDocuments(List.of(document(2L, "a.txt", "batch-2", terms("redis", 5))));

        assertThat(index.getTotalDocuments()).isEqualTo(1);
        assertThat(index.getPostingList("redis")).hasSize(1);
        assertThat(index.getPostingList("redis").get(0).getDocumentId()).isEqualTo(2L);
        assertThat(index.getAllDocumentIds()).doesNotContain(1L);
    }

    @Test
    void removingADocumentDropsItsPostingsAndEmptyTerms() {
        InvertedIndex index = new InvertedIndex();
        index.publishDocuments(List.of(
                document(1L, "a.txt", "batch-1", terms("redis", 3, "cache", 1)),
                document(2L, "b.txt", "batch-1", terms("redis", 1))
        ));

        index.removeDocument(1L);

        assertThat(index.getTotalDocuments()).isEqualTo(1);
        assertThat(index.getDocumentFrequency("redis")).isEqualTo(1);
        assertThat(index.getDocumentFrequency("cache")).isZero();
        assertThat(index.getPostingList("cache")).isEmpty();
    }

    @Test
    void concurrentPublicationAndReadsStayConsistent() throws Exception {
        InvertedIndex index = new InvertedIndex();
        int publishers = 4;
        int documentsPerPublisher = 25;
        CountDownLatch start = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        ExecutorService pool = Executors.newFixedThreadPool(8);

        try {
            for (int publisher = 0; publisher < publishers; publisher++) {
                final int publisherId = publisher;
                pool.submit(() -> {
                    try {
                        start.await();
                        for (int documentNumber = 0; documentNumber < documentsPerPublisher; documentNumber++) {
                            long id = (long) publisherId * 1000 + documentNumber;
                            index.publishDocuments(List.of(document(id, "file-" + id + ".txt", "batch-" + publisherId,
                                    terms("shared", 2, "unique" + id, 1))));
                        }
                    } catch (Throwable t) {
                        failure.compareAndSet(null, t);
                    }
                });
            }
            for (int reader = 0; reader < 4; reader++) {
                pool.submit(() -> {
                    try {
                        start.await();
                        for (int i = 0; i < 500; i++) {
                            for (Posting posting : index.getPostingList("shared")) {
                                if (posting.getDocumentId() == null) {
                                    throw new IllegalStateException("Corrupt posting observed");
                                }
                            }
                            index.getDocumentFrequency("shared");
                        }
                    } catch (Throwable t) {
                        failure.compareAndSet(null, t);
                    }
                });
            }
            start.countDown();
            pool.shutdown();
            assertThat(pool.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
        } finally {
            pool.shutdownNow();
        }

        assertThat(failure.get()).isNull();
        assertThat(index.getTotalDocuments()).isEqualTo(publishers * documentsPerPublisher);
        assertThat(index.getDocumentFrequency("shared")).isEqualTo(publishers * documentsPerPublisher);
        assertThat(index.getPostingList("shared")).doesNotHaveDuplicates();
    }
}
