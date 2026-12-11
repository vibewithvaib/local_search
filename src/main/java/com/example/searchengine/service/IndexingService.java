package com.example.searchengine.service;

import com.example.searchengine.batch.BatchRegistry;
import com.example.searchengine.batch.IndexingBatch;
import com.example.searchengine.batch.IndexingStatus;
import com.example.searchengine.batch.PublishedDocument;
import com.example.searchengine.batch.StagedDocument;
import com.example.searchengine.dto.BenchmarkResponse;
import com.example.searchengine.exception.IndexingException;
import com.example.searchengine.exception.ResourceNotFoundException;
import com.example.searchengine.search.InvertedIndex;
import com.example.searchengine.search.Tokenizer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Orchestrates asynchronous, batch-scoped indexing.
 *
 * <p>Each submitted file is one independent task on the shared executor. A task only stages its work
 * (read, tokenise, term frequencies); the batch publishes once, when the last file finishes, and only
 * if every file succeeded.</p>
 */
@Service
public class IndexingService {

    private static final Logger logger = LoggerFactory.getLogger(IndexingService.class);

    private final InvertedIndex invertedIndex;
    private final Tokenizer tokenizer;
    private final BatchRegistry batchRegistry;
    private final BatchPublisher batchPublisher;
    private final ExecutorService indexingExecutor;
    private final int threadPoolSize;
    private final String defaultDocumentsDir;
    private final String uploadDir;

    public IndexingService(InvertedIndex invertedIndex,
                           Tokenizer tokenizer,
                           BatchRegistry batchRegistry,
                           BatchPublisher batchPublisher,
                           @Qualifier("indexingExecutorService") ExecutorService indexingExecutor,
                           @Value("${search.index.thread-pool-size:4}") int threadPoolSize,
                           @Value("${search.index.documents-dir:./documents}") String defaultDocumentsDir,
                           @Value("${search.index.upload-dir:./uploads}") String uploadDir) {
        this.invertedIndex = invertedIndex;
        this.tokenizer = tokenizer;
        this.batchRegistry = batchRegistry;
        this.batchPublisher = batchPublisher;
        this.indexingExecutor = indexingExecutor;
        this.threadPoolSize = threadPoolSize;
        this.defaultDocumentsDir = defaultDocumentsDir;
        this.uploadDir = uploadDir;
    }

    /**
     * Creates a batch for every {@code .txt} file in the directory and submits it for asynchronous
     * indexing. Returns immediately with a batch id the caller can poll.
     */
    public IndexingBatch submitDirectory(String customDirPath) {
        String targetDir = (customDirPath != null && !customDirPath.isBlank()) ? customDirPath : defaultDocumentsDir;
        List<File> files = scanTextFiles(targetDir);
        if (files.isEmpty()) {
            throw new ResourceNotFoundException("No text (.txt) files found in directory: " + targetDir);
        }
        return submit(files, "directory:" + targetDir);
    }

    /**
     * Stores uploaded files and submits them as one batch.
     */
    public IndexingBatch submitUploadedFiles(MultipartFile[] uploads) {
        if (uploads == null || uploads.length == 0) {
            throw new IllegalArgumentException("At least one .txt file must be uploaded.");
        }

        Path targetDir = Paths.get(uploadDir, UUID.randomUUID().toString());
        try {
            Files.createDirectories(targetDir);
        } catch (IOException e) {
            throw new IndexingException("Could not create the upload directory", e);
        }

        List<File> files = new ArrayList<>(uploads.length);
        Set<String> seenNames = new HashSet<>();
        for (MultipartFile upload : uploads) {
            if (upload == null || upload.isEmpty()) {
                throw new IllegalArgumentException("Uploaded files must not be empty.");
            }
            String fileName = sanitiseFileName(upload.getOriginalFilename());
            if (!fileName.toLowerCase(Locale.ROOT).endsWith(".txt")) {
                throw new IllegalArgumentException("Only .txt files can be indexed: " + fileName);
            }
            if (!seenNames.add(fileName)) {
                throw new IllegalArgumentException("Duplicate file name in this upload: " + fileName);
            }
            Path destination = targetDir.resolve(fileName);
            try {
                upload.transferTo(destination);
            } catch (IOException e) {
                throw new IndexingException("Could not store uploaded file: " + fileName, e);
            }
            files.add(destination.toFile());
        }
        return submit(files, "upload:" + targetDir.getFileName());
    }

    /**
     * Registers the batch, then submits one independent task per file on the shared executor.
     * A rejected task is recorded as a failed file immediately, so the batch can still complete.
     */
    private IndexingBatch submit(List<File> files, String source) {
        String batchId = UUID.randomUUID().toString();
        IndexingBatch batch = new IndexingBatch(batchId, source, files, this::finalizeBatch);
        batchRegistry.register(batch);
        logger.info("Created indexing batch {} with {} file(s) from {}", batchId, files.size(), source);

        for (File file : files) {
            try {
                indexingExecutor.execute(() -> processFile(batch, file));
            } catch (RejectedExecutionException e) {
                batch.markFileFailed(file.getAbsolutePath(), "Task rejected by the indexing executor: queue is full");
                batch.fileCompleted();
                logger.warn("Rejected indexing task for {} in batch {}", file.getName(), batchId);
            } catch (RuntimeException e) {
                batch.markFileFailed(file.getAbsolutePath(), "Task submission failed: " + describe(e));
                batch.fileCompleted();
                logger.warn("Could not submit indexing task for {} in batch {}", file.getName(), batchId, e);
            }
        }
        return batch;
    }

    /**
     * Runs on an indexing worker thread. Everything it produces stays staged until the batch publishes.
     */
    private void processFile(IndexingBatch batch, File file) {
        String filePath = file.getAbsolutePath();
        try {
            if (Thread.currentThread().isInterrupted()) {
                throw new InterruptedException("Interrupted before indexing started");
            }
            StagedDocument staged = stage(file);
            batch.stage(staged);
            batch.markFileIndexed(filePath, staged.getWordCount());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            batch.markFileFailed(filePath, "Indexing task was interrupted");
        } catch (Throwable t) {
            batch.markFileFailed(filePath, describe(t));
            logger.warn("Failed to index {} in batch {}: {}", file.getName(), batch.getBatchId(), describe(t));
        } finally {
            batch.fileCompleted();
        }
    }

    /**
     * Reads, validates, tokenises and weighs one file without touching shared state.
     */
    private StagedDocument stage(File file) throws IOException, InterruptedException {
        if (!file.exists()) {
            throw new IndexingException("File does not exist: " + file.getName());
        }
        if (!file.isFile()) {
            throw new IndexingException("Not a regular file: " + file.getName());
        }
        if (!file.canRead()) {
            throw new IndexingException("File is not readable: " + file.getName());
        }
        if (file.length() == 0L) {
            throw new IndexingException("File is empty: " + file.getName());
        }

        String content = Files.readString(file.toPath(), StandardCharsets.UTF_8);
        List<String> tokens = tokenizer.tokenize(content);
        if (tokens.isEmpty()) {
            throw new IndexingException("File contains no indexable tokens: " + file.getName());
        }

        Map<String, Integer> termFrequencies = new HashMap<>();
        for (String token : tokens) {
            termFrequencies.merge(token, 1, Integer::sum);
        }
        return new StagedDocument(file.getAbsolutePath(), file.getName(), file.length(), tokens.size(), termFrequencies);
    }

    /**
     * Runs once per batch, on the worker that finished the last file. Publishes only when every file
     * succeeded; otherwise the whole batch fails and its staged data is discarded.
     */
    private void finalizeBatch(IndexingBatch batch) {
        int totalFiles = batch.getTotalFiles();
        long indexedFiles = batch.countFiles(IndexingStatus.INDEXED);

        if (indexedFiles != totalFiles) {
            batch.markFailed(String.format(
                    "%d of %d file(s) failed, so no document from this batch was published. Failures: %s",
                    totalFiles - indexedFiles, totalFiles, batch.describeFailure()));
            logger.warn("Batch {} failed: {}", batch.getBatchId(), batch.getMessage());
            return;
        }
        if (batch.hasDuplicateFileNames()) {
            batch.markFailed("Batch contains more than one file with the same name, so nothing was published.");
            logger.warn("Batch {} rejected: duplicate file names", batch.getBatchId());
            return;
        }

        try {
            List<PublishedDocument> published = batchPublisher.publish(batch.getBatchId(), batch.getStagedDocuments());
            batch.markIndexed(published);
            logger.info("Batch {} published {} document(s)", batch.getBatchId(), published.size());
        } catch (RuntimeException e) {
            batch.markFailed("Failed to publish batch index data: " + describe(e));
            logger.error("Batch {} could not be published", batch.getBatchId(), e);
        }
    }

    /**
     * Waits for a batch to reach a terminal state. Used at startup and by tests.
     */
    public boolean awaitCompletion(IndexingBatch batch, long timeoutMillis) {
        return batch.awaitCompletion(timeoutMillis, TimeUnit.MILLISECONDS);
    }

    /**
     * Benchmarks indexing throughput for 1, 2, 4 and 8 threads.
     *
     * <p>The comparison needs pools of different sizes, so each run uses a short-lived pool that is
     * shut down immediately. Benchmarks build into a throwaway index and write no metadata, so they
     * never disturb what users can search.</p>
     */
    public BenchmarkResponse runBenchmark(String customDirPath) {
        String targetDir = (customDirPath != null && !customDirPath.isBlank()) ? customDirPath : defaultDocumentsDir;
        List<File> files = scanTextFiles(targetDir);
        if (files.isEmpty()) {
            throw new ResourceNotFoundException("No text (.txt) files found in directory: " + targetDir);
        }

        int[] threadCounts = new int[]{1, 2, 4, 8};
        List<BenchmarkResponse.BenchmarkResult> results = new ArrayList<>();

        for (int threads : threadCounts) {
            ThreadPoolExecutor pool = new ThreadPoolExecutor(
                    threads, threads, 0L, TimeUnit.MILLISECONDS,
                    new LinkedBlockingQueue<>(), runnable -> {
                        Thread thread = new Thread(runnable, "benchmark-worker-" + threads);
                        thread.setDaemon(true);
                        return thread;
                    });
            try {
                InvertedIndex scratchIndex = new InvertedIndex();
                long start = System.currentTimeMillis();
                List<Callable<StagedDocument>> tasks = files.stream()
                        .map(file -> (Callable<StagedDocument>) () -> stage(file))
                        .collect(Collectors.toList());
                List<Future<StagedDocument>> futures = pool.invokeAll(tasks);

                List<PublishedDocument> documents = new ArrayList<>(futures.size());
                long documentId = 1L;
                for (Future<StagedDocument> future : futures) {
                    StagedDocument staged = future.get();
                    documents.add(new PublishedDocument(documentId++, "benchmark", staged.getFileName(),
                            staged.getWordCount(), staged.getTermFrequencies()));
                }
                scratchIndex.publishDocuments(documents);

                long timeTaken = System.currentTimeMillis() - start;
                double documentsPerSecond = timeTaken > 0
                        ? Math.round((files.size() * 1000.0 / timeTaken) * 10.0) / 10.0
                        : files.size();
                results.add(new BenchmarkResponse.BenchmarkResult(threads, timeTaken, documentsPerSecond));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IndexingException("Benchmark run was interrupted", e);
            } catch (ExecutionException e) {
                throw new IndexingException("Benchmark run failed: " + describe(e.getCause()), e.getCause());
            } finally {
                pool.shutdown();
                try {
                    if (!pool.awaitTermination(10, TimeUnit.SECONDS)) {
                        pool.shutdownNow();
                    }
                } catch (InterruptedException e) {
                    pool.shutdownNow();
                    Thread.currentThread().interrupt();
                }
            }
        }
        return new BenchmarkResponse(files.size(), results);
    }

    /**
     * Scans a directory recursively for {@code .txt} files.
     */
    public List<File> scanTextFiles(String dirPath) {
        Path path = Paths.get(dirPath);
        if (!Files.exists(path) || !Files.isDirectory(path)) {
            throw new ResourceNotFoundException("Target directory does not exist or is not a valid folder: " + dirPath);
        }
        try (Stream<Path> stream = Files.walk(path)) {
            return stream.filter(Files::isRegularFile)
                    .filter(file -> file.toString().toLowerCase(Locale.ROOT).endsWith(".txt"))
                    .map(Path::toFile)
                    .sorted()
                    .collect(Collectors.toList());
        } catch (IOException e) {
            throw new IndexingException("Failed to scan directory: " + dirPath, e);
        }
    }

    public int getThreadPoolSize() {
        return threadPoolSize;
    }

    private static String sanitiseFileName(String originalName) {
        if (originalName == null || originalName.isBlank()) {
            throw new IllegalArgumentException("Uploaded file must have a name.");
        }
        try {
            Path fileName = Paths.get(originalName).getFileName();
            if (fileName == null) {
                throw new IllegalArgumentException("Invalid file name: " + originalName);
            }
            return fileName.toString();
        } catch (InvalidPathException e) {
            throw new IllegalArgumentException("Invalid file name: " + originalName);
        }
    }

    private static String describe(Throwable throwable) {
        if (throwable == null) {
            return "unknown error";
        }
        String detail = throwable.getMessage();
        return detail == null || detail.isBlank() ? throwable.getClass().getSimpleName() : detail;
    }
}
