package com.example.searchengine;

import com.example.searchengine.batch.IndexingBatch;
import com.example.searchengine.service.IndexingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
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

    /**
     * Indexes the configured documents directory at startup.
     *
     * <p>Uses the same asynchronous batch path as any other submission, then waits (bounded) so the
     * index is ready before the first search. A missing or empty directory is not fatal.</p>
     */
    @Bean
    public ApplicationRunner initializer(IndexingService indexingService,
                                         @Value("${search.index.startup-indexing-enabled:true}") boolean enabled,
                                         @Value("${search.index.startup-wait-millis:30000}") long startupWaitMillis) {
        return args -> {
            if (!enabled) {
                logger.info("Startup indexing disabled");
                return;
            }
            logger.info("Initializing search index on startup...");
            try {
                IndexingBatch batch = indexingService.submitDirectory(null);
                boolean finished = indexingService.awaitCompletion(batch, startupWaitMillis);
                if (!finished) {
                    logger.warn("Startup batch {} did not finish within {} ms; indexing continues in the background",
                            batch.getBatchId(), startupWaitMillis);
                } else {
                    logger.info("Startup indexing finished with status {}: {}", batch.getStatus(), batch.getMessage());
                }
            } catch (Exception e) {
                logger.warn("Initial indexing skipped or failed during startup: {}", e.getMessage());
            }
        };
    }
}
