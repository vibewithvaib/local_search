package com.example.searchengine;

import com.example.searchengine.support.TestFiles;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Several batches indexed at once while several clients search: only INDEXED batches may ever appear,
 * and no search may fail because of concurrent indexing.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class ConcurrentBatchesTest {

    @Autowired
    private TestRestTemplate rest;

    @TempDir
    Path documentsDir;

    private JsonNode awaitBatch(String batchId) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 30_000;
        while (System.currentTimeMillis() < deadline) {
            ResponseEntity<JsonNode> response = rest.getForEntity("/api/index/batches/" + batchId, JsonNode.class);
            JsonNode body = response.getBody();
            if (body != null && !"PROCESSING".equals(body.path("status").asText())) {
                return body;
            }
            Thread.sleep(40);
        }
        throw new AssertionError("Batch " + batchId + " never reached a terminal status");
    }

    private int searchTotal(String query) {
        URI uri = UriComponentsBuilder.fromPath("/api/search").queryParam("q", query).build().encode().toUri();
        ResponseEntity<JsonNode> response = rest.getForEntity(uri, JsonNode.class);
        return response.getBody().path("totalResults").asInt();
    }

    private URI indexUri(Path directory) {
        return UriComponentsBuilder.fromPath("/api/index")
                .queryParam("dir", directory.toAbsolutePath().toString())
                .build().encode().toUri();
    }

    @Test
    void theSameFilesSubmittedTwiceAtOnceBothPublishWithoutColliding() throws Exception {
        Path directory = documentsDir.resolve("duplicate-submission");
        TestFiles.writeTextFile(directory, "one.txt", TestFiles.body("tardigrade", "microscopic"));
        TestFiles.writeTextFile(directory, "two.txt", TestFiles.body("tardigrade", "resilient"));
        TestFiles.writeTextFile(directory, "three.txt", TestFiles.body("tardigrade", "space"));

        ExecutorService clients = Executors.newFixedThreadPool(2);
        List<String> batchIds = new java.util.concurrent.CopyOnWriteArrayList<>();
        try {
            for (int i = 0; i < 2; i++) {
                clients.submit(() -> {
                    ResponseEntity<JsonNode> response = rest.postForEntity(indexUri(directory), null, JsonNode.class);
                    batchIds.add(response.getBody().path("batchId").asText());
                });
            }
            clients.shutdown();
            assertThat(clients.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
        } finally {
            clients.shutdownNow();
        }

        assertThat(batchIds).hasSize(2);
        for (String batchId : batchIds) {
            JsonNode batch = awaitBatch(batchId);
            // Both submissions publish: one replaces the other's rows by file name, neither collides.
            assertThat(batch.path("status").asText()).isEqualTo("INDEXED");
        }
        assertThat(searchTotal("tardigrade")).isEqualTo(3);
    }

    @Test
    void concurrentIndexingAndSearchingNeverExposeAFailedBatch() throws Exception {
        List<Path> successfulDirectories = new ArrayList<>();
        List<String> successfulTokens = new ArrayList<>();
        for (int batch = 1; batch <= 3; batch++) {
            Path directory = documentsDir.resolve("success-" + batch);
            String token = "tokenbatch" + batch;
            TestFiles.writeTextFile(directory, "doc-a-" + batch + ".txt", TestFiles.body(token, "alpha"));
            TestFiles.writeTextFile(directory, "doc-b-" + batch + ".txt", TestFiles.body(token, "beta"));
            TestFiles.writeTextFile(directory, "doc-c-" + batch + ".txt", TestFiles.body(token, "gamma"));
            successfulDirectories.add(directory);
            successfulTokens.add(token);
        }

        Path failingDirectory = documentsDir.resolve("failing");
        TestFiles.writeTextFile(failingDirectory, "visible-a.txt", TestFiles.body("leaktoken", "alpha"));
        TestFiles.writeTextFile(failingDirectory, "visible-b.txt", TestFiles.body("leaktoken", "beta"));
        TestFiles.writeEmptyFile(failingDirectory, "broken.txt");

        ExecutorService clients = Executors.newFixedThreadPool(6);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Set<String> leakedTokens = ConcurrentHashMap.newKeySet();
        AtomicBoolean keepSearching = new AtomicBoolean(true);
        CountDownLatch searchersReady = new CountDownLatch(2);

        try {
            for (int searcher = 0; searcher < 2; searcher++) {
                clients.submit(() -> {
                    searchersReady.countDown();
                    try {
                        while (keepSearching.get()) {
                            if (searchTotal("leaktoken") > 0) {
                                leakedTokens.add("leaktoken");
                            }
                            for (String token : successfulTokens) {
                                searchTotal(token);
                            }
                        }
                    } catch (Throwable t) {
                        failure.compareAndSet(null, t);
                    }
                });
            }
            searchersReady.await(5, TimeUnit.SECONDS);

            List<String> batchIds = new ArrayList<>();
            CountDownLatch submitted = new CountDownLatch(successfulDirectories.size() + 1);
            for (Path directory : successfulDirectories) {
                clients.submit(() -> {
                    try {
                        ResponseEntity<JsonNode> response = rest.postForEntity(indexUri(directory), null, JsonNode.class);
                        synchronized (batchIds) {
                            batchIds.add(response.getBody().path("batchId").asText());
                        }
                    } catch (Throwable t) {
                        failure.compareAndSet(null, t);
                    } finally {
                        submitted.countDown();
                    }
                });
            }
            clients.submit(() -> {
                try {
                    ResponseEntity<JsonNode> response = rest.postForEntity(indexUri(failingDirectory), null, JsonNode.class);
                    synchronized (batchIds) {
                        batchIds.add(response.getBody().path("batchId").asText());
                    }
                } catch (Throwable t) {
                    failure.compareAndSet(null, t);
                } finally {
                    submitted.countDown();
                }
            });

            assertThat(submitted.await(30, TimeUnit.SECONDS)).isTrue();
            assertThat(batchIds).hasSize(4);

            int indexedBatches = 0;
            int failedBatches = 0;
            for (String batchId : batchIds) {
                JsonNode batch = awaitBatch(batchId);
                assertThat(batch.path("processingFiles").asInt()).isZero();
                if ("INDEXED".equals(batch.path("status").asText())) {
                    indexedBatches++;
                } else if ("FAILED".equals(batch.path("status").asText())) {
                    failedBatches++;
                }
            }
            keepSearching.set(false);

            assertThat(indexedBatches).isEqualTo(3);
            assertThat(failedBatches).isEqualTo(1);
            assertThat(failure.get()).isNull();
            assertThat(leakedTokens).isEmpty();

            // After everything settles, the failing batch is still invisible and the good ones are searchable.
            assertThat(searchTotal("leaktoken")).isZero();
            for (String token : successfulTokens) {
                assertThat(searchTotal(token)).isEqualTo(3);
            }
        } finally {
            keepSearching.set(false);
            clients.shutdownNow();
        }
    }
}
