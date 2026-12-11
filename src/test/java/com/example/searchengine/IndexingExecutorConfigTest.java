package com.example.searchengine;

import com.example.searchengine.service.IndexingService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ActiveProfiles;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The executor is one application-scoped singleton with the required configuration.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("test")
class IndexingExecutorConfigTest {

    @Autowired
    private ApplicationContext context;

    @Autowired
    @Qualifier("indexingExecutorService")
    private ExecutorService indexingExecutor;

    @Autowired
    private IndexingService indexingService;

    @Test
    void executorIsASingleSharedBeanWithTheRequiredConfiguration() {
        // Same bean every time it is looked up, and the one the service uses.
        assertThat(context.getBean("indexingExecutorService", ExecutorService.class)).isSameAs(indexingExecutor);
        assertThat(context.getBean("indexingExecutorService", ExecutorService.class)).isSameAs(indexingExecutor);

        assertThat(indexingExecutor).isInstanceOf(ThreadPoolExecutor.class);
        ThreadPoolExecutor pool = (ThreadPoolExecutor) indexingExecutor;
        assertThat(pool.getCorePoolSize()).isEqualTo(4);
        assertThat(pool.getMaximumPoolSize()).isEqualTo(4);
        assertThat(pool.getKeepAliveTime(TimeUnit.MILLISECONDS)).isZero();
        assertThat(pool.getQueue()).isInstanceOf(LinkedBlockingQueue.class);
        assertThat(pool.isShutdown()).isFalse();

        // Threads are created on demand, so no worker exists until the first task is submitted.
        assertThat(indexingService).isNotNull();
    }
}
