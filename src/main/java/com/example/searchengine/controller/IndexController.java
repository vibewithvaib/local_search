package com.example.searchengine.controller;

import com.example.searchengine.batch.BatchRegistry;
import com.example.searchengine.batch.IndexingBatch;
import com.example.searchengine.dto.BatchStatusResponse;
import com.example.searchengine.dto.BenchmarkResponse;
import com.example.searchengine.dto.IndexingResponse;
import com.example.searchengine.exception.ResourceNotFoundException;
import com.example.searchengine.service.IndexingService;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/index")
public class IndexController {

    private final IndexingService indexingService;
    private final BatchRegistry batchRegistry;

    public IndexController(IndexingService indexingService, BatchRegistry batchRegistry) {
        this.indexingService = indexingService;
        this.batchRegistry = batchRegistry;
    }

    /**
     * Submits a directory of .txt files for asynchronous indexing.
     * POST /api/index
     * POST /api/index?dir=./documents
     * Returns 202 with the batch id; poll the batch status endpoint for the outcome.
     */
    @PostMapping
    public ResponseEntity<IndexingResponse> indexDocuments(@RequestParam(value = "dir", required = false) String customDir) {
        long start = System.currentTimeMillis();
        IndexingBatch batch = indexingService.submitDirectory(customDir);
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(IndexingResponse.fromBatch(batch, System.currentTimeMillis() - start, indexingService.getThreadPoolSize()));
    }

    /**
     * Uploads one or more .txt files and submits them as a single batch.
     * POST /api/index/files (multipart/form-data, part name "files")
     */
    @PostMapping(path = "/files", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<IndexingResponse> uploadFiles(@RequestParam("files") MultipartFile[] files) {
        long start = System.currentTimeMillis();
        IndexingBatch batch = indexingService.submitUploadedFiles(files);
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(IndexingResponse.fromBatch(batch, System.currentTimeMillis() - start, indexingService.getThreadPoolSize()));
    }

    /**
     * Returns the status of one batch, including each file's status.
     * GET /api/index/batches/{batchId}
     */
    @GetMapping("/batches/{batchId}")
    public ResponseEntity<BatchStatusResponse> getBatch(@PathVariable("batchId") String batchId) {
        IndexingBatch batch = batchRegistry.find(batchId)
                .orElseThrow(() -> new ResourceNotFoundException("No indexing batch found with id: " + batchId));
        return ResponseEntity.ok(new BatchStatusResponse(batch));
    }

    /**
     * Lists batches, newest first.
     * GET /api/index/batches
     */
    @GetMapping("/batches")
    public ResponseEntity<List<BatchStatusResponse>> listBatches() {
        List<BatchStatusResponse> batches = batchRegistry.findAll().stream()
                .map(BatchStatusResponse::new)
                .collect(Collectors.toList());
        return ResponseEntity.ok(batches);
    }

    /**
     * Runs a multithreaded benchmarking test comparing 1, 2, 4, and 8 thread pool sizes.
     * The benchmark uses throwaway pools and a throwaway index, so live search is unaffected.
     * POST /api/index/benchmark
     */
    @PostMapping("/benchmark")
    public ResponseEntity<BenchmarkResponse> runBenchmark(@RequestParam(value = "dir", required = false) String customDir) {
        return ResponseEntity.ok(indexingService.runBenchmark(customDir));
    }
}
