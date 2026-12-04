package com.xucheng.worker;

import com.xucheng.application.TaskClaimService;
import com.xucheng.config.XuchengProperties;
import com.xucheng.domain.ClaimedTask;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

/**
 * Polls the database queue and dispatches claimed tasks onto a bounded worker pool. The
 * semaphore bounds concurrent in-flight tasks to {@code worker.concurrency}; the poller never
 * claims more tasks than it has free capacity for.
 */
@Component
@ConditionalOnProperty(name = "xucheng.worker.enabled", havingValue = "true", matchIfMissing = true)
public class TaskWorker implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(TaskWorker.class);

    private final TaskClaimService claimService;
    private final TaskExecutionEngine engine;
    private final ExecutorService taskWorkerPool;
    private final XuchengProperties properties;
    private final WorkerIdentity identity;
    private final Semaphore capacity;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private Thread poller;

    public TaskWorker(TaskClaimService claimService, TaskExecutionEngine engine, ExecutorService taskWorkerPool,
            XuchengProperties properties, WorkerIdentity identity) {
        this.claimService = claimService;
        this.engine = engine;
        this.taskWorkerPool = taskWorkerPool;
        this.properties = properties;
        this.identity = identity;
        this.capacity = new Semaphore(properties.getWorker().getConcurrency());
    }

    @Override
    public void start() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        poller = new Thread(this::pollLoop, "xucheng-worker-poller");
        poller.setDaemon(true);
        poller.start();
        log.info("Task worker started: id={}, concurrency={}", identity.id(),
                properties.getWorker().getConcurrency());
    }

    private void pollLoop() {
        long interval = properties.getWorker().getPollInterval().toMillis();
        while (running.get()) {
            try {
                pollOnce();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (RuntimeException e) {
                log.warn("Poll cycle failed: {}", e.getMessage(), e);
            }
            if (!running.get()) {
                break;
            }
            try {
                Thread.sleep(Math.max(50, interval));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }

    private void pollOnce() throws InterruptedException {
        int free = capacity.availablePermits();
        if (free <= 0) {
            return;
        }
        int want = Math.min(properties.getWorker().getBatchSize(), free);
        List<ClaimedTask> claimed = claimService.claim(identity.id(), want);
        for (ClaimedTask task : claimed) {
            if (!capacity.tryAcquire()) {
                log.warn("No free worker capacity while dispatching task {}", task.task().id());
                return;
            }
            try {
                taskWorkerPool.submit(() -> {
                    try {
                        engine.execute(task);
                    } catch (RuntimeException e) {
                        log.error("Task execution crashed for {}", task.task().id(), e);
                    } finally {
                        capacity.release();
                    }
                });
            } catch (RejectedExecutionException e) {
                capacity.release();
                log.warn("Worker pool rejected task {}", task.task().id());
            }
        }
    }

    @Override
    public void stop() {
        if (!running.compareAndSet(true, false)) {
            return;
        }
        if (poller != null) {
            poller.interrupt();
        }
        taskWorkerPool.shutdown();
        try {
            if (!taskWorkerPool.awaitTermination(30, java.util.concurrent.TimeUnit.SECONDS)) {
                taskWorkerPool.shutdownNow();
            }
        } catch (InterruptedException e) {
            taskWorkerPool.shutdownNow();
            Thread.currentThread().interrupt();
        }
        log.info("Task worker stopped: id={}", identity.id());
    }

    @Override
    public boolean isRunning() {
        return running.get();
    }
}