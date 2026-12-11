package com.example.searchengine;

import com.example.searchengine.support.TestFiles;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

/**
 * End-to-end HTTP behaviour of the indexing and search APIs.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class SearchEngineApiTest {

    @Autowired
    private TestRestTemplate rest;

    @TempDir
    Path documentsDir;

    private ResponseEntity<JsonNode> submitDirectory(Path directory) {
        URI uri = UriComponentsBuilder.fromPath("/api/index")
                .queryParam("dir", directory.toAbsolutePath().toString())
                .build().encode().toUri();
        return rest.postForEntity(uri, null, JsonNode.class);
    }

    private JsonNode awaitBatch(String batchId) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 20_000;
        JsonNode latest = null;
        while (System.currentTimeMillis() < deadline) {
            ResponseEntity<JsonNode> response = rest.getForEntity("/api/index/batches/" + batchId, JsonNode.class);
            latest = response.getBody();
            if (latest != null && !"PROCESSING".equals(latest.path("status").asText())) {
                return latest;
            }
            Thread.sleep(50);
        }
        fail("Batch " + batchId + " did not reach a terminal status; last seen: " + latest);
        return latest;
    }

    private JsonNode search(String query) {
        URI uri = UriComponentsBuilder.fromPath("/api/search")
                .queryParam("q", query)
                .build().encode().toUri();
        return rest.getForEntity(uri, JsonNode.class).getBody();
    }

    @Test
    void submissionIsAsynchronousAndReturnsAPollableBatch() throws Exception {
        Path directory = documentsDir.resolve("basic");
        TestFiles.writeTextFile(directory, "redis.txt", TestFiles.body("redis", "caching", "memory"));
        TestFiles.writeTextFile(directory, "spring.txt", TestFiles.body("spring", "dependency", "injection"));

        ResponseEntity<JsonNode> submission = submitDirectory(directory);

        assertThat(submission.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        JsonNode body = submission.getBody();
        assertThat(body.path("batchId").asText()).isNotBlank();
        assertThat(body.path("documentsIndexed").asInt()).isEqualTo(2);
        assertThat(body.path("threadPoolSize").asInt()).isEqualTo(4);
        assertThat(body.path("batchStatus").asText()).isIn("PROCESSING", "INDEXED");

        JsonNode finished = awaitBatch(body.path("batchId").asText());
        assertThat(finished.path("status").asText()).isEqualTo("INDEXED");
        assertThat(finished.path("indexedFiles").asInt()).isEqualTo(2);
        assertThat(finished.path("failedFiles").asInt()).isZero();
        assertThat(finished.path("files")).hasSize(2);
        for (JsonNode file : finished.path("files")) {
            assertThat(file.path("status").asText()).isEqualTo("INDEXED");
            assertThat(file.path("documentId").asLong()).isPositive();
            assertThat(file.path("wordCount").asInt()).isPositive();
        }

        JsonNode results = search("redis caching");
        assertThat(results.path("totalResults").asInt()).isEqualTo(1);
        assertThat(results.path("results").get(0).path("documentName").asText()).isEqualTo("redis.txt");

        // Document metadata is readable and carries the publishing batch id.
        long documentId = finished.path("files").get(0).path("documentId").asLong();
        JsonNode document = rest.getForEntity("/api/documents/" + documentId, JsonNode.class).getBody();
        assertThat(document.path("fileName").asText()).isNotBlank();
        assertThat(document.path("batchId").asText()).isEqualTo(body.path("batchId").asText());
    }

    @Test
    void failedBatchIsNotSearchableAndDoesNotAffectSuccessfulBatches() throws Exception {
        Path good = documentsDir.resolve("good-batch");
        TestFiles.writeTextFile(good, "wombat.txt", TestFiles.body("wombat", "burrow"));
        TestFiles.writeTextFile(good, "quokka.txt", TestFiles.body("quokka", "smile"));

        JsonNode goodSubmission = submitDirectory(good).getBody();
        JsonNode goodBatch = awaitBatch(goodSubmission.path("batchId").asText());
        assertThat(goodBatch.path("status").asText()).isEqualTo("INDEXED");

        Path mixed = documentsDir.resolve("mixed-batch");
        TestFiles.writeTextFile(mixed, "platypus.txt", TestFiles.body("platypus", "monotreme"));
        TestFiles.writeTextFile(mixed, "echidna.txt", TestFiles.body("echidna", "spines"));
        TestFiles.writeEmptyFile(mixed, "empty.txt");

        JsonNode mixedSubmission = submitDirectory(mixed).getBody();
        JsonNode mixedBatch = awaitBatch(mixedSubmission.path("batchId").asText());

        assertThat(mixedBatch.path("status").asText()).isEqualTo("FAILED");
        assertThat(mixedBatch.path("totalFiles").asInt()).isEqualTo(3);
        assertThat(mixedBatch.path("failedFiles").asInt()).isEqualTo(1);
        assertThat(mixedBatch.path("processingFiles").asInt()).isZero();
        assertThat(mixedBatch.path("message").asText()).contains("no document from this batch was published");

        // None of the three files in the failed batch is searchable, including the two that indexed.
        assertThat(search("platypus").path("totalResults").asInt()).isZero();
        assertThat(search("echidna").path("totalResults").asInt()).isZero();
        assertThat(search("monotreme").path("totalResults").asInt()).isZero();

        // The independent batch is still searchable.
        assertThat(search("wombat").path("totalResults").asInt()).isEqualTo(1);
        assertThat(search("quokka").path("totalResults").asInt()).isEqualTo(1);
    }

    @Test
    void uploadedFilesAreIndexedAsOneBatch() throws Exception {
        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("files", new ByteArrayResource(TestFiles.body("narwhal", "tusks").getBytes(StandardCharsets.UTF_8)) {
            @Override
            public String getFilename() {
                return "narwhal.txt";
            }
        });
        form.add("files", new ByteArrayResource(TestFiles.body("beluga", "white").getBytes(StandardCharsets.UTF_8)) {
            @Override
            public String getFilename() {
                return "beluga.txt";
            }
        });

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        ResponseEntity<JsonNode> submission = rest.postForEntity("/api/index/files",
                new HttpEntity<>(form, headers), JsonNode.class);

        assertThat(submission.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        JsonNode batch = awaitBatch(submission.getBody().path("batchId").asText());
        assertThat(batch.path("status").asText()).isEqualTo("INDEXED");
        assertThat(batch.path("indexedFiles").asInt()).isEqualTo(2);
        assertThat(search("narwhal").path("totalResults").asInt()).isEqualTo(1);
    }

    @Test
    void deletingADocumentRemovesItFromSearch() throws Exception {
        Path directory = documentsDir.resolve("delete-me");
        TestFiles.writeTextFile(directory, "axolotl.txt", TestFiles.body("axolotl", "regeneration"));

        JsonNode submission = submitDirectory(directory).getBody();
        JsonNode batch = awaitBatch(submission.path("batchId").asText());
        long documentId = batch.path("files").get(0).path("documentId").asLong();
        assertThat(search("axolotl").path("totalResults").asInt()).isEqualTo(1);

        ResponseEntity<JsonNode> deletion = rest.exchange("/api/documents/" + documentId, HttpMethod.DELETE, null, JsonNode.class);

        assertThat(deletion.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(search("axolotl").path("totalResults").asInt()).isZero();
    }

    @Test
    void invalidRequestsReturnMeaningfulErrorsWithoutStackTrace() {
        ResponseEntity<JsonNode> unknownBatch = rest.getForEntity("/api/index/batches/does-not-exist", JsonNode.class);
        assertThat(unknownBatch.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(unknownBatch.getBody().path("message").asText()).contains("does-not-exist");

        ResponseEntity<JsonNode> unknownDocument = rest.getForEntity("/api/documents/999999", JsonNode.class);
        assertThat(unknownDocument.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);

        ResponseEntity<JsonNode> blankQuery = rest.getForEntity("/api/search?q=", JsonNode.class);
        assertThat(blankQuery.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        ResponseEntity<JsonNode> missingQuery = rest.getForEntity("/api/search", JsonNode.class);
        assertThat(missingQuery.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        ResponseEntity<JsonNode> missingDirectory = rest.postForEntity("/api/index?dir=/tmp/definitely-not-here-12345", null, JsonNode.class);
        assertThat(missingDirectory.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(missingDirectory.getBody().has("trace")).isFalse();
        assertThat(missingDirectory.getBody().path("message").asText()).doesNotContain("com.example");
    }
}
