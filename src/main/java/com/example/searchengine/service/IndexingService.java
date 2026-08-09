package com.example.searchengine.service;

import com.example.searchengine.dto.BenchmarkResponse;
import com.example.searchengine.dto.IndexingResponse;
import com.example.searchengine.entity.Document;
import com.example.searchengine.exception.IndexingException;
import com.example.searchengine.exception.ResourceNotFoundException;
import com.example.searchengine.repository.DocumentRepository;
import com.example.searchengine.search.InvertedIndex;
import com.example.searchengine.search.Tokenizer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
public class IndexingService {

    private static final Logger logger = LoggerFactory.getLogger(IndexingService.class);

    private final DocumentRepository documentRepository;
    private final InvertedIndex invertedIndex;
    private final Tokenizer tokenizer;
    private final ExecutorService defaultExecutorService;

    @Value("${search.index.documents-dir:./documents}")
    private String defaultDocumentsDir;

    @Value("${search.index.thread-pool-size:4}")
    private int configuredThreadPoolSize;

    public IndexingService(DocumentRepository documentRepository,
                           InvertedIndex invertedIndex,
                           Tokenizer tokenizer,
                           @Qualifier("indexingExecutorService") ExecutorService defaultExecutorService) {
        this.documentRepository = documentRepository;
        this.invertedIndex = invertedIndex;
        this.tokenizer = tokenizer;
        this.defaultExecutorService = defaultExecutorService;
    }

    /**
     * Rebuilds search index concurrently using the default configured executor service.
     */
    public IndexingResponse indexDocuments(String customDirPath) {
        String targetDirStr = (customDirPath != null && !customDirPath.isBlank()) ? customDirPath : defaultDocumentsDir;
        long startTime = System.currentTimeMillis();

        List<File> files = scanTextFiles(targetDirStr);
        if (files.isEmpty()) {
            throw new ResourceNotFoundException("No text (.txt) files found in directory: " + targetDirStr);
        }

        // Clear existing in-memory index for a clean rebuild
        invertedIndex.clear();

        int totalWords = executeIndexingWithPool(files, defaultExecutorService);

        long timeTaken = System.currentTimeMillis() - startTime;
        logger.info("Indexed {} documents ({} total words) in {} ms using {} threads",
                files.size(), totalWords, timeTaken, configuredThreadPoolSize);

        return new IndexingResponse(
                "Document indexing completed successfully.",
                files.size(),
                totalWords,
                timeTaken,
                configuredThreadPoolSize
        );
    }

    /**
     * Core concurrent indexing logic. Submits tasks to executor service and awaits completion.
     */
    private int executeIndexingWithPool(List<File> files, ExecutorService executorService) {
        List<Callable<DocumentProcessResult>> tasks = files.stream()
                .map(file -> (Callable<DocumentProcessResult>) () -> processAndSaveDocument(file))
                .collect(Collectors.toList());

        int totalWordCount = 0;
        try {
            List<Future<DocumentProcessResult>> futures = executorService.invokeAll(tasks);
            for (Future<DocumentProcessResult> future : futures) {
                DocumentProcessResult result = future.get();
                // Safely update thread-safe inverted index
                invertedIndex.addDocument(
                        result.document.getId(),
                        result.document.getFileName(),
                        result.termFrequencies,
                        result.document.getWordCount()
                );
                totalWordCount += result.document.getWordCount();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IndexingException("Indexing process was interrupted", e);
        } catch (ExecutionException e) {
            throw new IndexingException("Error processing document during concurrent indexing: " + e.getCause().getMessage(), e);
        }

        return totalWordCount;
    }

    /**
     * Processes individual document file: tokenizes, saves/updates MySQL record.
     */
    private DocumentProcessResult processAndSaveDocument(File file) throws IOException {
        String content = Files.readString(file.toPath());
        List<String> tokens = tokenizer.tokenize(content);

        Map<String, Integer> termFrequencies = new HashMap<>();
        for (String token : tokens) {
            termFrequencies.put(token, termFrequencies.getOrDefault(token, 0) + 1);
        }

        String fileName = file.getName();
        String filePath = file.getAbsolutePath();
        long fileSize = file.length();
        int wordCount = tokens.size();

        // Update or insert MySQL document metadata
        Document doc = documentRepository.findByFileName(fileName)
                .orElseGet(Document::new);

        doc.setFileName(fileName);
        doc.setFilePath(filePath);
        doc.setFileSize(fileSize);
        doc.setWordCount(wordCount);
        doc.setIndexedAt(LocalDateTime.now());

        Document savedDoc = documentRepository.save(doc);

        return new DocumentProcessResult(savedDoc, termFrequencies);
    }

    /**
     * Benchmarks indexing performance across different thread pool sizes (1, 2, 4, 8 threads).
     */
    public BenchmarkResponse runBenchmark(String customDirPath) {
        String targetDirStr = (customDirPath != null && !customDirPath.isBlank()) ? customDirPath : defaultDocumentsDir;
        List<File> files = scanTextFiles(targetDirStr);

        if (files.isEmpty()) {
            throw new ResourceNotFoundException("No text (.txt) files found in directory: " + targetDirStr);
        }

        int[] threadCounts = new int[]{1, 2, 4, 8};
        List<BenchmarkResponse.BenchmarkResult> benchmarkResults = new ArrayList<>();

        for (int threads : threadCounts) {
            ExecutorService customExecutor = Executors.newFixedThreadPool(threads);
            try {
                // Clear index before each run
                invertedIndex.clear();

                long start = System.currentTimeMillis();
                executeIndexingWithPool(files, customExecutor);
                long timeTaken = System.currentTimeMillis() - start;

                double docsPerSec = timeTaken > 0 ? (files.size() * 1000.0) / timeTaken : files.size();
                benchmarkResults.add(new BenchmarkResponse.BenchmarkResult(threads, timeTaken, Math.round(docsPerSec * 10.0) / 10.0));
            } finally {
                customExecutor.shutdown();
            }
        }

        return new BenchmarkResponse(files.size(), benchmarkResults);
    }

    /**
     * Utility method to scan directory for text files.
     */
    private List<File> scanTextFiles(String dirPath) {
        Path path = Paths.get(dirPath);
        if (!Files.exists(path) || !Files.isDirectory(path)) {
            throw new ResourceNotFoundException("Target directory does not exist or is not a valid folder: " + dirPath);
        }

        try (Stream<Path> stream = Files.walk(path)) {
            return stream.filter(Files::isRegularFile)
                    .filter(p -> p.toString().endsWith(".txt"))
                    .map(Path::toFile)
                    .collect(Collectors.toList());
        } catch (IOException e) {
            throw new IndexingException("Failed to scan directory: " + dirPath, e);
        }
    }

    private static class DocumentProcessResult {
        final Document document;
        final Map<String, Integer> termFrequencies;

        DocumentProcessResult(Document document, Map<String, Integer> termFrequencies) {
            this.document = document;
            this.termFrequencies = termFrequencies;
        }
    }
}
