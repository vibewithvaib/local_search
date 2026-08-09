package com.example.searchengine.concurrency;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

@Configuration
public class IndexingExecutorConfig {

    private static final Logger logger = LoggerFactory.getLogger(IndexingExecutorConfig.class);

    @Value("${search.index.thread-pool-size:4}")
    private int threadPoolSize;

    @Bean(name = "indexingExecutorService")
    public ExecutorService indexingExecutorService() {
        logger.info("Initializing Indexing ExecutorService with thread pool size: {}", threadPoolSize);

        ThreadFactory namedThreadFactory = new ThreadFactory() {
            private final AtomicInteger threadNumber = new AtomicInteger(1);

            @Override
            public Thread newThread(Runnable r) {
                Thread thread = new Thread(r);
                thread.setName("indexing-worker-" + threadNumber.getAndIncrement());
                thread.setDaemon(true);
                return thread;
            }
        };

        return new ThreadPoolExecutor(
                threadPoolSize,
                threadPoolSize,
                60L, TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(2000),
                namedThreadFactory,
                new ThreadPoolExecutor.CallerRunsPolicy()
        );
    }
}
