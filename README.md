# Concurrent Local Search Engine

A high-performance, multithreaded backend text document search engine built with **Java 17, Spring Boot 3, MySQL, and Core Java Concurrency**.

The application parses and indexes local `.txt` documents concurrently using an `ExecutorService` thread pool, maintains a lock-free `ConcurrentHashMap`-backed inverted index in application memory, ranks search results using custom **TF-IDF** and **Cosine Similarity** vector space algorithms, and exposes clean REST endpoints while persisting document metadata in MySQL.

---

## Technical Stack & Architecture

- **Language**: Java 17+
- **Framework**: Spring Boot 3.2.3 (Web, JPA)
- **Database**: MySQL 8.0 (Document metadata persistence)
- **Concurrency**: `ThreadPoolExecutor`, `Callable`, `Future`, `ConcurrentHashMap`
- **Search Algorithms**: Custom `Tokenizer` (stop-words filtering), `InvertedIndex`, `TfIdfCalculator`, `CosineSimilarityCalculator`
- **Architecture**: Single Spring Boot Monolith

---

## Directory Structure

```text
concurrent-local-search-engine
├── pom.xml
├── README.md
├── DESIGN_DECISIONS.md
├── documents/                       # Local text documents directory
│   ├── java.txt
│   ├── spring.txt
│   ├── redis.txt
│   ├── python.txt
│   ├── backend.txt
│   └── database.txt
└── src
    └── main
        ├── java
        │   └── com
        │       └── example
        │           └── searchengine
        │               ├── SearchEngineApplication.java
        │               ├── concurrency
        │               │   └── IndexingExecutorConfig.java
        │               ├── controller
        │               │   ├── SearchController.java
        │               │   ├── IndexController.java
        │               │   └── DocumentController.java
        │               ├── dto
        │               │   ├── SearchResponse.java
        │               │   ├── SearchResult.java
        │               │   ├── DocumentResponse.java
        │               │   ├── IndexingResponse.java
        │               │   └── BenchmarkResponse.java
        │               ├── entity
        │               │   └── Document.java
        │               ├── exception
        │               │   ├── GlobalExceptionHandler.java
        │               │   ├── ResourceNotFoundException.java
        │               │   └── IndexingException.java
        │               ├── repository
        │               │   └── DocumentRepository.java
        │               ├── search
        │               │   ├── Tokenizer.java
        │               │   ├── InvertedIndex.java
        │               │   ├── TfIdfCalculator.java
        │               │   └── CosineSimilarityCalculator.java
        │               └── service
        │                   ├── SearchService.java
        │                   ├── IndexingService.java
        │                   └── DocumentService.java
        └── resources
            └── application.properties
```

---

## Configuration (`application.properties`)

```properties
# Database Settings (MySQL)
spring.datasource.url=jdbc:mysql://localhost:3306/search_engine_db?createDatabaseIfNotExist=true&useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC
spring.datasource.username=root
spring.datasource.password=root

# Thread Pool & Documents Configuration
search.index.thread-pool-size=4
search.index.documents-dir=./documents
```

---

## How to Run

1. Ensure MySQL is running on `localhost:3306` with user `root` and password `root`.
2. Compile and start the Spring Boot application:

```bash
mvn spring-boot:run
```

3. On startup, the application automatically scans and indexes documents in `./documents`.

---

## REST API Documentation

### 1. Index Documents Concurrently
* **HTTP Method**: `POST /api/index`
* **Optional Parameter**: `dir` (custom folder path)
* **Response**:
```json
{
    "message": "Document indexing completed successfully.",
    "documentsIndexed": 6,
    "totalWordCount": 360,
    "timeTakenMs": 45,
    "threadPoolSize": 4
}
```

### 2. Search Documents
* **HTTP Method**: `GET /api/search?q=redis caching&limit=10`
* **Response**:
```json
{
    "query": "redis caching",
    "totalResults": 2,
    "results": [
        {
            "documentId": 5,
            "documentName": "redis.txt",
            "score": 0.0804
        },
        {
            "documentId": 3,
            "documentName": "backend.txt",
            "score": 0.0247
        }
    ]
}
```

### 3. Get Document Metadata
* **HTTP Method**: `GET /api/documents/{id}`
* **Response**:
```json
{
    "id": 5,
    "fileName": "redis.txt",
    "filePath": "C:\\Users\\Admin\\Desktop\\local_search\\documents\\redis.txt",
    "fileSize": 491,
    "wordCount": 58,
    "indexedAt": "2026-08-08T23:47:28.294111"
}
```

### 4. Delete Document
* **HTTP Method**: `DELETE /api/documents/{id}`
* **Response**:
```json
{
    "message": "Document successfully deleted.",
    "deletedDocumentId": 5
}
```

### 5. Run Multithreaded Performance Benchmark
* **HTTP Method**: `POST /api/index/benchmark`
* **Response**:
```json
{
    "totalDocuments": 6,
    "results": [
        { "threads": 1, "timeTakenMs": 93, "documentsPerSecond": 64.5 },
        { "threads": 2, "timeTakenMs": 42, "documentsPerSecond": 142.9 },
        { "threads": 4, "timeTakenMs": 30, "documentsPerSecond": 200.0 },
        { "threads": 8, "timeTakenMs": 22, "documentsPerSecond": 272.7 }
    ]
}
```

---

## Key Design Decisions

Refer to [`DESIGN_DECISIONS.md`](file:///c:/Users/Admin/Desktop/local_search/DESIGN_DECISIONS.md) for detailed reasoning on:
1. Why Spring Boot?
2. Why an in-memory search index?
3. Why MySQL?
4. Why ConcurrentHashMap?
5. Why ThreadPoolExecutor?
6. Why TF-IDF?
7. Why Cosine Similarity?
8. Why a Monolith?
