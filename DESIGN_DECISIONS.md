# Architectural Design Decisions — Concurrent Local Search Engine

This document outlines the rationale behind key technical, architectural, and design decisions made for the **Concurrent Local Search Engine** backend.

---

### Decision 1 — Why Spring Boot?

**Context & Requirements:**
The backend requires robust REST API endpoints, dependency injection, clean modular separation, and seamless integration with relational databases.

**Reasoning:**
* **Dependency Injection & Lifecycle Management**: Spring Boot's IoC container manages singleton service components, search algorithms, repositories, and custom thread pools cleanly.
* **Production-Ready REST APIs**: `@RestController` annotations provide clear HTTP mappings (`GET`, `POST`, `DELETE`) with built-in request parameter handling, JSON serialization/deserialization via Jackson, and `@RestControllerAdvice` error handling.
* **Data Access Integration**: Spring Data JPA streamlines persistence operations without boilerplate SQL code while retaining control over transactional boundaries.

---

### Decision 2 — Why an In-Memory Search Index?

**Context & Requirements:**
Traditional search applications often integrate external search engines like Elasticsearch or Apache Lucene.

**Reasoning:**
* **Data Structure Demonstration**: Keeping the inverted index in application memory demonstrates mastery of Core Java data structures (`ConcurrentHashMap`, `Set`, `PriorityQueue`) and custom algorithms.
* **Low Latency & High Throughput**: In-memory lookups eliminate network hops and disk I/O bottlenecks during search query execution.
* **Focused Backend Scope**: Eliminates operational overhead and external infrastructure dependencies, keeping the application completely self-contained.

---

### Decision 3 — Why MySQL?

**Context & Requirements:**
Document metadata (such as file paths, file sizes, word counts, and indexing timestamps) needs durable relational storage.

**Reasoning:**
* **Durable Metadata Storage**: Relational SQL database provides ACID compliance for structured document metadata.
* **Separation of Concerns**: In-memory storage is optimized for rapid token lookup and scoring, while MySQL handles persistent record tracking and administrative CRUD lookups.
* **Avoid Database Search Bottlenecks**: Avoids storing individual word posting lists in relational tables or performing costly `LIKE %term%` full-table scans.

---

### Decision 4 — Why ConcurrentHashMap?

**Context & Requirements:**
During document indexing, multiple worker threads concurrently parse text files, calculate term frequencies, and update shared posting lists.

**Reasoning:**
* **Lock-Free Read Operations**: `ConcurrentHashMap` uses fine-grained segment hashing and compare-and-swap (CAS) atomic operations, allowing concurrent reads without blocking writer threads.
* **Atomic Compute Operations**: `computeIfAbsent()` creates a term's posting list atomically, without an explicit `synchronized` block.
* **Avoid Global Locking**: Standard `HashMap` with global synchronized methods would serialize worker thread access and destroy multithreaded performance gains.
* **Thread-safe map, not thread-safe values**: a `ConcurrentHashMap` of mutable posting maps does not make those maps safe to read while they change. Posting lists are therefore `CopyOnWriteArrayList<Posting>` of immutable entries: readers iterate a stable snapshot, and a document's entry is replaced rather than mutated.

---

### Decision 5 — Why ThreadPoolExecutor?

**Context & Requirements:**
When indexing a directory containing hundreds or thousands of files, task execution strategy dictates memory utilization and CPU utilization.

**Reasoning:**
* **Thread Reuse & Bounded Resources**: Creating `new Thread()` per document causes excessive context switching and memory allocation overhead. A fixed `ThreadPoolExecutor` caps concurrent thread allocation to available CPU cores (`Runtime.getRuntime().availableProcessors()`).
* **Task Queue Management**: Unprocessed document indexing tasks wait cleanly in a `LinkedBlockingQueue` until worker threads become available.
* **AbortPolicy**: a full queue surfaces a `RejectedExecutionException` to the submitter, which records that file as failed. `CallerRunsPolicy` was rejected because it would run indexing on the HTTP request thread, making submission synchronous and hiding overload instead of reporting it.
* **One bean, explicit shutdown**: the pool is a singleton bean; `IndexingExecutorLifecycle` fails in-flight batches, calls `shutdown()`, waits a bounded time, then interrupts what is left.

---

### Decision 6 — Why TF-IDF?

**Context & Requirements:**
Search results must rank documents based on statistical term relevance rather than basic keyword matching.

**Reasoning:**
* **Term Frequency (TF)**: Rewards documents where the query term appears frequently relative to total document length.
* **Inverse Document Frequency (IDF)**: Penalizes ubiquitous words (e.g. "code", "system") and highlights rare, highly specific terms.
* **Deterministic & Fast**: TF-IDF provides mathematically sound relevance scoring without requiring heavy vector databases, embeddings, or LLM inference engines.

---

### Decision 7 — Why Cosine Similarity?

**Context & Requirements:**
Matching multi-word search queries against documents requires measuring orientation similarity between query and document vectors.

**Reasoning:**
* **Length Invariance**: Raw vector dot products favor longer documents simply because they contain more words. Cosine similarity divides by vector Euclidean norms ($\|Q\| \cdot \|D\|$), normalizing for document length.
* **Normalized Range**: Produces a bounded similarity score between $0.0$ (no term overlap) and $1.0$ (identical term orientation), suitable for sorting search results via `PriorityQueue`.

---

### Decision 8 — Why a Monolith?

**Context & Requirements:**
The application must execute fast local search indexing and retrieval with minimal complexity.

**Reasoning:**
* **Zero Network Latency**: Processing inverted index lookups in the same JVM process eliminates RPC overhead, serialization penalties, and network partition failure modes.
* **Single Deployment Artifact**: A single runnable JAR contains all controllers, services, algorithms, thread pools, and persistence layers.
* **Demonstrates Core Software Engineering**: Proves that clean architecture, concurrency design, and algorithmic selection create a performant system without unnecessary distributed system bloat.


---

### Decision 9 - Why batch-scoped staging?

**Context & Requirements:**
A submission of several files must be all-or-nothing: if one file fails, none of that batch may be
searchable, and other batches must keep working.

**Reasoning:**
* **Publish once, at the end**: each task stages its own result (term frequencies, word count,
  metadata) on the batch. Only when every file has succeeded does one step write the database rows and
  append the postings.
* **Nothing to undo**: a failed batch never touched shared state, so there is no rollback to get wrong
  and no window in which a search can observe a half-published batch.
* **Bounded scope**: the batch's staged data is discarded when it finishes, so memory does not grow
  with indexing history.

---

### Decision 10 - Why is search visibility checked twice?

**Context & Requirements:**
"A document is searchable if and only if its batch is INDEXED" must hold while batches are being
published and searched at the same time.

**Reasoning:**
* **Physical**: unpublished batches have no postings and no rows at all.
* **Logical**: `SearchService` also checks `BatchRegistry.isBatchSearchable` for every candidate.
* **Ordering**: publication happens before the batch flips to `INDEXED`, so a search that runs during
  publication sees postings whose batch is still `PROCESSING` and skips them. A batch is never marked
  `INDEXED` before its documents are in the index.
* **Failure direction**: any race resolves towards hiding a document, never towards exposing one that
  is not published.

---

### Decision 11 - Why true cosine similarity?

**Context & Requirements:**
Results must be ranked by similarity between the query vector and the document vector, independent of
document length.

**Reasoning:**
* Dividing only by `||Q||` gives the projection of the document onto the query, which still rewards
  longer documents that repeat a term.
* `(Q . D) / (||Q|| * ||D||)` normalises both vectors, so a short precise document can outrank a long
  one that mentions the term more often in absolute terms.
* Document magnitudes are cached per index version, because a publication changes both the document set
  and every IDF weight.

---

### Decision 12 - Why is the benchmark isolated?

**Context & Requirements:**
The benchmark compares throughput at 1, 2, 4 and 8 threads.

**Reasoning:**
* Comparing pool sizes requires more than one pool, so each run creates a short-lived
  `ThreadPoolExecutor` and shuts it down in a `finally` block. Indexing requests never use those pools.
* The original implementation cleared the live index and refilled it with benchmark data, which
  silently replaced what users could search. The benchmark now builds into a throwaway `InvertedIndex`
  and writes no metadata, so it is read-only with respect to application state.
