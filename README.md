# Concurrent Local Search Engine

A multithreaded backend text search engine built with **Java 17, Spring Boot 3, MySQL and core Java concurrency**.

`.txt` documents are indexed concurrently on a shared `ThreadPoolExecutor`. The inverted index lives in
application memory as a `ConcurrentHashMap` of copy-on-write posting lists, and results are ranked with
custom **TF-IDF** and **cosine similarity**. Document metadata is persisted in MySQL.

Indexing is asynchronous and **batch-scoped**: a submitted set of files becomes searchable only when
every file in it has indexed successfully. One failing file fails the whole batch, and nothing from
that batch is published.

---

## Technical stack

- **Language**: Java 17+
- **Framework**: Spring Boot 3.2.3 (Web, JPA, Validation-free, no extra frameworks)
- **Database**: MySQL 8.0 for document metadata only
- **Concurrency**: `ThreadPoolExecutor`, `ConcurrentHashMap`, `CopyOnWriteArrayList`, atomics, latches
- **Search**: custom `Tokenizer` (stop-word filtering), `InvertedIndex`, `TfIdfCalculator`,
  `CosineSimilarityCalculator`
- **Tests**: JUnit 5, AssertJ, Mockito, MockMvc-free `TestRestTemplate`, H2 in memory (test scope only)

---

## Directory structure

```text
concurrent-local-search-engine
├── pom.xml
├── README.md
├── DESIGN_DECISIONS.md
├── REVIEW_AND_CHANGES.md            # review notes, batch model, assumptions
├── documents/                       # sample .txt documents
└── src
    ├── main
    │   ├── java/com/example/searchengine
    │   │   ├── SearchEngineApplication.java
    │   │   ├── batch/               # batch and per-file state, staging, registry
    │   │   │   ├── BatchRegistry.java
    │   │   │   ├── IndexingBatch.java
    │   │   │   ├── IndexingStatus.java
    │   │   │   ├── FileIndexingState.java
    │   │   │   ├── StagedDocument.java
    │   │   │   └── PublishedDocument.java
    │   │   ├── concurrency/
    │   │   │   ├── IndexingExecutorConfig.java
    │   │   │   └── IndexingExecutorLifecycle.java
    │   │   ├── controller/          # index, search, document endpoints
    │   │   ├── dto/
    │   │   ├── entity/
    │   │   ├── exception/
    │   │   ├── repository/
    │   │   ├── search/              # index, tokenizer, TF-IDF, cosine
    │   │   └── service/             # indexing, publishing, search, documents
    │   └── resources/application.properties
    └── test
        ├── java/com/example/searchengine/   # unit and integration tests
        └── resources/application-test.properties
```

---

## Configuration (`application.properties`)

```properties
# Database (document metadata)
spring.datasource.url=jdbc:mysql://localhost:3306/search_engine_db?createDatabaseIfNotExist=true&useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC
spring.datasource.username=root
spring.datasource.password=root

# Indexing
search.index.thread-pool-size=4            # core = max = 4
search.index.queue-capacity=2000           # bounded queue, rejection is reported
search.index.shutdown-timeout-seconds=30   # grace period before interrupting tasks
search.index.max-retained-batches=100      # completed batches kept for status lookups
search.index.startup-indexing-enabled=true
search.index.startup-wait-millis=30000
search.index.documents-dir=./documents
search.index.upload-dir=./uploads
```

---

## How to run

1. Start MySQL on `localhost:3306` with user `root` / password `root` (or edit the datasource).
2. `mvn spring-boot:run`
3. The application indexes `./documents` at startup through the normal batch path and waits for it.

Run the tests (no database needed, they use H2 in memory):

```bash
mvn test
```

---

## REST API

### 1. Index a directory (asynchronous)

* `POST /api/index`
* Optional query parameter: `dir` (defaults to `search.index.documents-dir`)
* Returns `202 Accepted` immediately:

```json
{
  "message": "Indexing initiated for 3 file(s).",
  "batchId": "5802a614-4690-4efa-857a-e48283af595f",
  "batchStatus": "PROCESSING",
  "documentsIndexed": 3,
  "totalWordCount": 0,
  "timeTakenMs": 2,
  "threadPoolSize": 4,
  "files": [ { "fileName": "redis.txt", "status": "PROCESSING", "wordCount": 0, "documentId": null } ]
}
```

### 2. Upload files (asynchronous)

* `POST /api/index/files` with `multipart/form-data`, part name `files` (one or more `.txt` files)
* Same `202` payload as above. All uploaded files form one batch.

### 3. Batch status

* `GET /api/index/batches/{batchId}`

```json
{
  "batchId": "ea8707fd-dcae-4e3c-88bd-a11a8d456bdc",
  "status": "FAILED",
  "source": "directory:/tmp/demo/mixed",
  "totalFiles": 3,
  "indexedFiles": 2,
  "failedFiles": 1,
  "processingFiles": 0,
  "message": "1 of 3 file(s) failed, so no document from this batch was published. Failures: broken-empty.txt: File is empty: broken-empty.txt",
  "files": [
    { "fileName": "broken-empty.txt", "status": "FAILED", "message": "File is empty: broken-empty.txt" },
    { "fileName": "elastic.txt", "status": "INDEXED", "wordCount": 8, "documentId": null }
  ]
}
```

### 4. List batches

* `GET /api/index/batches` (newest first)

### 5. Search

* `GET /api/search?q=redis caching&limit=10`
* Only documents from `INDEXED` batches are returned.

```json
{
  "query": "redis caching",
  "totalResults": 2,
  "results": [
    { "documentId": 6, "documentName": "redis.txt", "score": 0.4255 },
    { "documentId": 2, "documentName": "backend.txt", "score": 0.1408 }
  ]
}
```

### 6. Document metadata and delete

* `GET /api/documents/{id}` -> metadata, including the publishing `batchId`
* `DELETE /api/documents/{id}` -> removes the row and the document's index entries

### 7. Benchmark

* `POST /api/index/benchmark` -> 1, 2, 4 and 8 thread runs with documents/second
* Runs against throwaway pools and a throwaway index, so it never disturbs live search

---

## Concurrency and batch semantics

- **One executor for the application.** Core 4, max 4, keep-alive 0, `LinkedBlockingQueue`,
  `AbortPolicy`. Every indexing request reuses it.
- **One index for the application.** `ConcurrentHashMap<String, CopyOnWriteArrayList<Posting>>`, one
  publication lock for writers, lock-free reads.
- **One task per file.** A task validates, reads, tokenises and builds term frequencies, then stages the
  result on its batch. Exceptions are caught per task.
- **Batch atomicity.** Staged data is published only when every file in the batch succeeded. Any
  failure, including a rejected or interrupted task, marks the batch `FAILED` and discards the staged
  data. Other batches are unaffected.
- **Search visibility.** A document is searchable if and only if its batch is `INDEXED`. This is
  enforced both by publishing late and by filtering candidates on batch status.
- **Graceful shutdown.** In-flight batches are failed, the pool is shut down, tasks get the configured
  grace period, and remaining work is interrupted.

Details and rationale: [REVIEW_AND_CHANGES.md](REVIEW_AND_CHANGES.md) and
[DESIGN_DECISIONS.md](DESIGN_DECISIONS.md).
