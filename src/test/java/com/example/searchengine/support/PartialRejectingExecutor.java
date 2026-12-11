package com.example.searchengine.support;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Test double that runs the first N tasks inline and rejects every later submission, reproducing an
 * executor that is full part-way through a batch.
 */
public class PartialRejectingExecutor extends AbstractExecutorService {

    private final int tasksToAccept;
    private final AtomicInteger submissions = new AtomicInteger();
    private volatile boolean shutdown;

    public PartialRejectingExecutor(int tasksToAccept) {
        this.tasksToAccept = tasksToAccept;
    }

    @Override
    public void execute(Runnable command) {
        if (shutdown) {
            throw new RejectedExecutionException("Executor has been shut down");
        }
        if (submissions.incrementAndGet() > tasksToAccept) {
            throw new RejectedExecutionException("Task queue is full");
        }
        command.run();
    }

    @Override
    public void shutdown() {
        shutdown = true;
    }

    @Override
    public List<Runnable> shutdownNow() {
        shutdown = true;
        return Collections.emptyList();
    }

    @Override
    public boolean isShutdown() {
        return shutdown;
    }

    @Override
    public boolean isTerminated() {
        return shutdown;
    }

    @Override
    public boolean awaitTermination(long timeout, TimeUnit unit) {
        return shutdown;
    }
}
