package com.example.searchengine.controller;

import com.example.searchengine.dto.BenchmarkResponse;
import com.example.searchengine.dto.IndexingResponse;
import com.example.searchengine.service.IndexingService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/index")
public class IndexController {

    private final IndexingService indexingService;

    public IndexController(IndexingService indexingService) {
        this.indexingService = indexingService;
    }

    /**
     * Starts / rebuilds the document search index concurrently.
     * POST /api/index
     * POST /api/index?dir=./documents
     */
    @PostMapping
    public ResponseEntity<IndexingResponse> indexDocuments(@RequestParam(value = "dir", required = false) String customDir) {
        IndexingResponse response = indexingService.indexDocuments(customDir);
        return ResponseEntity.ok(response);
    }

    /**
     * Runs a multithreaded benchmarking test comparing 1, 2, 4, and 8 thread pool sizes.
     * POST /api/index/benchmark
     */
    @PostMapping("/benchmark")
    public ResponseEntity<BenchmarkResponse> runBenchmark(@RequestParam(value = "dir", required = false) String customDir) {
        BenchmarkResponse response = indexingService.runBenchmark(customDir);
        return ResponseEntity.ok(response);
    }
}
