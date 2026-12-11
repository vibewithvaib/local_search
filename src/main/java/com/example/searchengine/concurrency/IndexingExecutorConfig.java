package com.example.searchengine.concurrency;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The single indexing thread pool for the whole application.
 *
 * <p>One bean, created with the Spring context, shared by every indexing request for the lifetime of
 * the application. Shutdown is handled explicitly by {@link IndexingExecutorLifecycle}, so this bean
 * declares no destroy method of its own.</p>
 */
@Configuration
public class IndexingExecutorConfig {

    private static final Logger logger = LoggerFactory.getLogger(IndexingExecutorConfig.class);

    private final int threadPoolSize;
    private final int queueCapacity;

    public IndexingExecutorConfig(@Value("${search.index.thread-pool-size:4}") int threadPoolSize,
                                  @Value("${search.index.queue-capacity:2000}") int queueCapacity) {
        this.threadPoolSize = threadPoolSize;
        this.queueCapacity = queueCapacity;
    }

    @Bean(name = "indexingExecutorService", destroyMethod = "")
    public ThreadPoolExecutor indexingExecutorService() {
        ThreadFactory namedThreadFactory = new ThreadFactory() {
            private final AtomicInteger threadNumber = new AtomicInteger(1);

            @Override
            public Thread newThread(Runnable runnable) {
                Thread thread = new Thread(runnable, "indexing-worker-" + threadNumber.getAndIncrement());
                thread.setDaemon(true);
                // A task that escapes its own try/catch must not silently disappear.
                thread.setUncaughtExceptionHandler((failedThread, error) ->
                        logger.error("Uncaught error in {}", failedThread.getName(), error));
                return thread;
            }
        };

        ThreadPoolExecutor executor = new ThreadPoolExecutor(
                threadPoolSize,
                threadPoolSize,
                0L,
                TimeUnit.MILLISECONDS,
                new LinkedBlockingQueue<>(Math.max(1, queueCapacity)),
                namedThreadFactory,
                // AbortPolicy: rejection is reported to the submitter, which records the file as FAILED.
                new ThreadPoolExecutor.AbortPolicy()
        );
        executor.allowCoreThreadTimeOut(false);

        logger.info("Indexing executor created: core={}, max={}, keepAlive=0ms, queue=LinkedBlockingQueue({})",
                threadPoolSize, threadPoolSize, Math.max(1, queueCapacity));
        return executor;
    }
}
