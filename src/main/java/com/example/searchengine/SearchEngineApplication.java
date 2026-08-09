package com.example.searchengine;

import com.example.searchengine.service.IndexingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
public class SearchEngineApplication {

    private static final Logger logger = LoggerFactory.getLogger(SearchEngineApplication.class);

    public static void main(String[] args) {
        SpringApplication.run(SearchEngineApplication.class, args);
    }

    @Bean
    public ApplicationRunner initializer(IndexingService indexingService) {
        return args -> {
            logger.info("Initializing search index on startup...");
            try {
                indexingService.indexDocuments(null);
                logger.info("Startup search index initialization completed.");
            } catch (Exception e) {
                logger.warn("Initial indexing skipped or failed during startup: {}", e.getMessage());
            }
        };
    }
}
