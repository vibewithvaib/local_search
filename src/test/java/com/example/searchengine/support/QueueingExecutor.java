package com.example.searchengine.support;

import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;

/**
 * Test double that accepts tasks and holds them, so a batch can be observed while it is still
 * PROCESSING. {@link #runAllQueued()} executes them on the calling thread.
 */
public class QueueingExecutor extends AbstractExecutorService {

    private final Queue<Runnable> queued = new ConcurrentLinkedQueue<>();
    private volatile boolean shutdown;

    @Override
    public void execute(Runnable command) {
        if (shutdown) {
            throw new RejectedExecutionException("Executor has been shut down");
        }
        queued.add(command);
    }

    @Override
    public void shutdown() {
        shutdown = true;
    }

    @Override
    public List<Runnable> shutdownNow() {
        shutdown = true;
        List<Runnable> pending = new ArrayList<>(queued);
        queued.clear();
        return pending;
    }

    @Override
    public boolean isShutdown() {
        return shutdown;
    }

    @Override
    public boolean isTerminated() {
        return shutdown && queued.isEmpty();
    }

    @Override
    public boolean awaitTermination(long timeout, TimeUnit unit) {
        return isTerminated();
    }

    public int queuedTaskCount() {
        return queued.size();
    }

    public int runAllQueued() {
        int executed = 0;
        Runnable task;
        while ((task = queued.poll()) != null) {
            task.run();
            executed++;
        }
        return executed;
    }
}
