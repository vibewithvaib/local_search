# Review and Update: Concurrent Local Search Engine

This document covers what the project looked like before the review, what changed, and how the
concurrency and batch guarantees work. The architecture is unchanged: Java 17, Spring Boot 3, one
`ThreadPoolExecutor`, an in-memory `ConcurrentHashMap` inverted index, TF-IDF and cosine similarity.
No new runtime dependencies, no database for index data, no external search engine.

---

## 1. Existing implementation and changes made

### What was there

The application was a Spring Boot monolith with a clean package split: `controller`, `service`,
`search`, `concurrency`, `entity`, `repository`, `dto`, `exception`. It scanned a directory of `.txt`
files, tokenised them, built an inverted index in memory, and ranked results with TF-IDF and cosine
similarity. Document metadata was persisted with Spring Data JPA.

It compiled and started, but the concurrency and consistency guarantees were not there:

| # | Problem in the original code |
|---|---|
| 1 | `POST /api/index` was synchronous and blocked until every file finished, so there was no "indexing initiated" response and nothing to poll. |
| 2 | No batch concept at all: no batch id, no batch status, no per-file status. |
| 3 | `indexDocuments` called `invertedIndex.clear()` first, then `invokeAll` and `future.get()` in a loop, adding documents to the shared index one by one as futures completed. A search could see a half-built index, and a failure in the middle left the index half-populated with the old content already wiped. |
| 4 | The first `ExecutionException` aborted the loop. Documents already added stayed searchable, and the remaining futures were never collected. |
| 5 | Posting lists were `ConcurrentHashMap<Long, Integer>`, not `CopyOnWriteArrayList`, and `getPostingList` returned an unmodifiable *view* of the live map, so a concurrent publish could be observed mid-change. |
| 6 | Executor: keep-alive 60s, `CallerRunsPolicy` (a rejected task ran on the HTTP thread, so submission was not asynchronous and rejection was never surfaced), no uncaught-exception handling, and no explicit graceful shutdown. |
| 7 | `runBenchmark` created four extra thread pools and called `invertedIndex.clear()`, then filled the live index with benchmark data. Calling the benchmark endpoint replaced what users could search. |
| 8 | Cosine similarity divided by `||Q||` only, not `||Q|| * ||D||`, so it measured projection rather than cosine similarity. |
| 9 | `Document` rows were written inside each worker task, so a failed batch left metadata rows for documents that were never searchable. |
| 10 | The generic exception handler returned `ex.getMessage()`, which could leak internals. |

### What changed

* Indexing is asynchronous and batch-scoped. `POST /api/index` and `POST /api/index/files` return
  `202 Accepted` with a batch id; `GET /api/index/batches/{batchId}` reports batch and per-file status.
* Each file is staged by its own task and nothing reaches the shared index or the database until the
  whole batch has succeeded. A failed batch publishes nothing and writes no metadata rows.
* The index uses `ConcurrentHashMap<String, CopyOnWriteArrayList<Posting>>`, one publication lock for
  writers only, and lock-free reads.
* The executor is a single application bean with the required configuration (4 / 4 / keep-alive 0 /
  `LinkedBlockingQueue`), `AbortPolicy` so rejection is visible, and explicit graceful shutdown.
* The benchmark now runs against throwaway pools and a throwaway index, so it cannot disturb live
  search.
* Cosine similarity is real cosine similarity.
* Errors are consistent, meaningful, and free of stack traces and internal class names.

---

## 2. Classes and components modified

| File | Change |
|---|---|
| `search/InvertedIndex.java` | Rewritten. `term -> CopyOnWriteArrayList<Posting>`, per-document stats, single-writer publication lock, replace-on-republish, no duplicate postings, version counter for caches. |
| `search/Posting.java` | **New.** Immutable posting entry (document id + term frequency), equality on document id. |
| `search/CosineSimilarityCalculator.java` | Fixed to `(Q.D) / (||Q|| * ||D||)`; added an overload that takes a precomputed document magnitude. |
| `batch/IndexingStatus.java` | **New.** `PROCESSING`, `INDEXED`, `FAILED`. |
| `batch/IndexingBatch.java` | **New.** Batch state machine: per-file states, staged data, pending-task accounting, one-shot finalisation, terminal-state guard. |
| `batch/FileIndexingState.java` | **New.** Per-file status, message, word count, document id. |
| `batch/StagedDocument.java` | **New.** A file's prepared index data, held by the batch only. |
| `batch/PublishedDocument.java` | **New.** A staged document with its database id, ready for the index. |
| `batch/BatchRegistry.java` | **New.** Application-scoped batch store, the source of truth for search visibility, with bounded retention. |
| `service/IndexingService.java` | Rewritten around batch submission, staging, finalisation, and a non-destructive benchmark. |
| `service/BatchPublisher.java` | **New.** Publishes one staged batch: metadata rows and index entries in one transaction, with index cleanup if publication fails. |
| `service/SearchService.java` | Rewritten: candidates from postings, batch-visibility filter, true cosine with a cached document magnitude per index version. |
| `concurrency/IndexingExecutorConfig.java` | 4 / 4 / keep-alive 0 / `LinkedBlockingQueue` / `AbortPolicy`, named threads with an uncaught-exception handler. |
| `concurrency/IndexingExecutorLifecycle.java` | **New.** Graceful shutdown: fail in-flight batches, `shutdown()`, bounded `awaitTermination`, then `shutdownNow()`. |
| `controller/IndexController.java` | Async submission (`202`), upload endpoint, batch status and batch list endpoints. |
| `dto/IndexingResponse.java`, `dto/BatchStatusResponse.java`, `dto/FileStatusResponse.java` | Submission acknowledgement and batch/file status payloads. |
| `entity/Document.java`, `dto/DocumentResponse.java` | Added the publishing `batchId` so metadata and index entries can be traced to one batch. |
| `exception/GlobalExceptionHandler.java` | Consistent error bodies, no internal messages for unexpected failures, `400` for bad parameters, `413` for oversized uploads. |
| `SearchEngineApplication.java` | Startup indexing goes through the same batch path and waits (bounded) before serving. |
| `application.properties` | Queue capacity, shutdown timeout, retained batches, upload directory, upload limits. |
| `pom.xml` | `spring-boot-starter-test` and H2, **test scope only**. Production dependencies are unchanged. |

---

## 3. How the shared executor and inverted index work

**Executor.** `IndexingExecutorConfig` declares one `ThreadPoolExecutor` bean named
`indexingExecutorService`: core 4, max 4, keep-alive 0 ms, `LinkedBlockingQueue` (capacity from
`search.index.queue-capacity`, default 2000), named daemon threads `indexing-worker-N`, and
`AbortPolicy`. It is created with the Spring context and injected into `IndexingService`; no request
creates a pool. `AbortPolicy` matters: when the queue is full the submitter gets a
`RejectedExecutionException` it can record, instead of silently running indexing on the HTTP thread.

**Index.** `InvertedIndex` is a singleton component holding:

```
ConcurrentHashMap<String, CopyOnWriteArrayList<Posting>> index     // term -> postings
ConcurrentHashMap<Long, DocumentStats>                  documents  // docId -> file name, word count, batch id, term frequencies
ConcurrentHashMap<String, Long>                         fileNameToDocumentId
Object publicationLock; volatile long version;
```

Writers (`publishDocuments`, `removeDocument`) take the single publication lock, so a batch is applied
as one step and republishing a file replaces its postings instead of appending duplicates. Readers
never take the lock: `getPostingList` returns the copy-on-write list, which can be iterated safely
while a publication is in progress. `version` increments on every publication so `SearchService` can
invalidate cached document magnitudes.

---

## 4. How asynchronous indexing works

1. `POST /api/index?dir=...` or `POST /api/index/files` resolves the files.
2. `IndexingService.submit` creates an `IndexingBatch` (id, source, one `FileIndexingState` per file,
   all `PROCESSING`), registers it in `BatchRegistry`, and returns immediately.
3. One independent task per file is submitted to the shared executor. A rejected submission is
   recorded as a failed file on the spot.
4. Each task stages its file: validate (exists, readable, not empty), read UTF-8, tokenise, build term
   frequencies. Nothing shared is touched. On success the file becomes `INDEXED`; on any throwable it
   becomes `FAILED` with a message.
5. Every task, successful or not, calls `batch.fileCompleted()` in a `finally` block.
6. The last caller finalises the batch (see section 5).
7. Clients poll `GET /api/index/batches/{batchId}` for status and per-file detail.

Exceptions are contained per task: `processFile` catches `Throwable`, so one file failing never kills
another task and never reaches the executor's uncaught handler.

---

## 5. Batch-level success and failure handling

`IndexingBatch` tracks a countdown of submitted files. The batch reaches a terminal state exactly
once, guarded by an `AtomicBoolean` and the batch monitor:

* If every file is `INDEXED`, the staged documents are published (`BatchPublisher`) and only then does
  the batch become `INDEXED`.
* If any file is `FAILED`, the batch becomes `FAILED`, its staged data is discarded, and nothing is
  written to the database or the index.
* A rejected task is a failed file, so it still decrements the countdown. That is what stops a batch
  from being stuck in `PROCESSING` when the executor refuses work.
* On application shutdown, `BatchRegistry.failInFlightBatches` marks every unfinished batch `FAILED`
  before the pool stops, and the terminal-state guard prevents a late task from publishing it.

Per-file statuses still report what actually happened. In a batch of five where one file fails, four
files read `INDEXED` and one reads `FAILED`; the batch reads `FAILED` and none of the five is
searchable.

---

## 6. How partial indexing is prevented from becoming searchable

Two independent mechanisms, so the invariant does not depend on a status field alone:

1. **Nothing is published early.** A task only produces a `StagedDocument` held by its batch. Postings
   and metadata rows are created by `BatchPublisher.publish`, which runs once, after the last file has
   finished, and only when every file succeeded. A failed batch therefore has no postings to leak.
2. **Search filters on the batch.** `SearchService` asks `BatchRegistry.isBatchSearchable(batchId)`
   for every candidate document, and only `INDEXED` batches pass. Publication happens before the batch
   flips to `INDEXED`, so a search running mid-publication sees postings whose batch is still
   `PROCESSING` and skips them. After the flip, both are visible.

The order (publish, then flip) also means the reverse cannot happen: a batch is never `INDEXED` while
its documents are missing from the index.

A failed batch never clears the whole index. It simply never publishes; other batches are untouched.

---

## 7. How concurrent indexing and searching stay safe

* Posting lists are copy-on-write, so readers iterate a stable snapshot while writers replace entries.
* Writes to the index are serialised by one publication lock, which is held only for the short
  application of a batch. Reads never acquire it.
* Document statistics live in a `ConcurrentHashMap`; publication puts them before the batch flips to
  `INDEXED`.
* If a reader ever sees a posting whose document statistics are not yet visible, `getBatchId` returns
  `null`, `isBatchSearchable(null)` is false, and the document is skipped. Races resolve towards
  invisibility, never towards exposing an unpublished document.
* Batch accounting uses atomics (`AtomicInteger`, `AtomicBoolean`, `CountDownLatch`), so no thread can
  finalise a batch twice or miss the last file.
* `SearchService` holds no locks and mutates nothing shared; its only state is a per-document magnitude
  cache keyed by the index version.

---

## 8. Assumptions and limitations

1. **MySQL is still the metadata store.** The project already used JPA + MySQL for document metadata
   and that was preserved. Batch state and the inverted index are in memory only, as required. Tests
   use H2 in memory through a test-only dependency, so the test suite needs no database server.
2. **Document identity is the file name**, matching the existing unique constraint. Indexing a file
   with the same name from a different directory replaces the earlier document. Two files with the
   same name inside one batch fail the batch with a clear message rather than silently overwriting.
3. **Empty or stop-word-only files fail their batch.** The spec lists an empty file as a failure
   scenario; a document with no indexable tokens could never be found by search, so it is treated as a
   failure rather than as an indexed empty document.
4. **Index and batch state are lost on restart**, by design. Startup re-indexes the configured
   directory as one batch.
5. **Publication is inside the publishing transaction.** If the database transaction fails after the
   index was updated, the index entries are removed and the transaction rolls back. A failure at commit
   time itself (after a successful flush) is not compensated; it is a very small window with a single
   database.
6. **The benchmark still needs pools of different sizes.** Those pools are created and shut down inside
   the benchmark call, build into a throwaway index, and write no metadata. They are not used for
   indexing requests.
7. **Scoring cost is per candidate.** Document magnitudes are cached per index version, but a search
   still reads the term frequencies of each candidate document. That is fine for a local in-memory
   engine and keeps the index the single source of truth.
8. **Uploaded files are kept on disk** under `search.index.upload-dir` so they can be re-read; there is
   no cleanup task for that directory.

---

## Verification

22 automated tests (`mvn test`), all passing:

* `BatchVisibilityTest` (Spring context, executor controlled so tasks queue): documents of a
  `PROCESSING` batch are invisible until publication; a batch with one failing file publishes nothing
  and leaves another batch searchable; no document in the index belongs to a non-`INDEXED` batch.
* `TaskRejectionTest` (unit, controlled executors): all tasks rejected -> batch `FAILED`, nothing
  published, no file left `PROCESSING`; 4 of 5 accepted and staged, 5th rejected -> batch `FAILED`,
  staged files discarded, index empty; a batch submitted after shutdown still reaches a terminal state.
* `SearchEngineApiTest` (real HTTP): `202` submission with a pollable batch, per-file statuses and
  document ids, search hits, failed-batch invisibility, multipart upload, delete removes from search,
  `404`/`400` error bodies without internals.
* `ConcurrentBatchesTest` (real HTTP): three successful batches and one failing batch indexed at once
  while two clients search continuously; the failing batch's tokens never appear, and after settling
  the three good tokens each return three documents.
* `GracefulShutdownTest`: shutdown marks in-flight batches terminal, the pool terminates, and later
  submissions fail their batch instead of hanging.
* `IndexingExecutorConfigTest`: one bean, core 4, max 4, keep-alive 0, `LinkedBlockingQueue`.
* `InvertedIndexTest`, `CosineSimilarityCalculatorTest`: publication, replacement without duplicates,
  removal, concurrent publish/read, cosine maths.
