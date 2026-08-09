package com.example.searchengine.controller;

import com.example.searchengine.dto.SearchResponse;
import com.example.searchengine.service.SearchService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/search")
public class SearchController {

    private final SearchService searchService;

    public SearchController(SearchService searchService) {
        this.searchService = searchService;
    }

    /**
     * Executes TF-IDF & Cosine Similarity search over indexed documents.
     * GET /api/search?q=redis caching
     * GET /api/search?q=redis caching&limit=5
     */
    @GetMapping
    public ResponseEntity<SearchResponse> search(
            @RequestParam("q") String query,
            @RequestParam(value = "limit", defaultValue = "10") int limit) {
        SearchResponse response = searchService.search(query, limit);
        return ResponseEntity.ok(response);
    }
}
