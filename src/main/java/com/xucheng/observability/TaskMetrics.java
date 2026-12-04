package com.xucheng.observability;

import com.xucheng.config.XuchengProperties;
import com.xucheng.domain.TaskStatus;
import com.xucheng.persistence.OutboxRepository;
import com.xucheng.persistence.TaskRepository;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

/**
 * Registers low-cardinality gauges for the task queue. Labels never include taskId, so metric
 * cardinality stays bounded regardless of task volume.
 */
@Component
public class TaskMetrics {

    public TaskMetrics(TaskRepository taskRepository, OutboxRepository outboxRepository,
            MeterRegistry registry, XuchengProperties properties) {
        registerStatusGauge(registry, taskRepository, "xucheng.tasks.queued", TaskStatus.QUEUED);
        registerStatusGauge(registry, taskRepository, "xucheng.tasks.running", TaskStatus.RUNNING);
        registerStatusGauge(registry, taskRepository, "xucheng.tasks.retry_wait", TaskStatus.RETRY_WAIT);
        registerStatusGauge(registry, taskRepository, "xucheng.tasks.succeeded", TaskStatus.SUCCEEDED);
        registerStatusGauge(registry, taskRepository, "xucheng.tasks.failed", TaskStatus.FAILED);
        registerStatusGauge(registry, taskRepository, "xucheng.tasks.cancelled", TaskStatus.CANCELLED);
        registry.gauge("xucheng.outbox.dead", outboxRepository, r -> r.countByStatus("DEAD"));
        registry.gauge("xucheng.worker.concurrency", properties,
                p -> p.getWorker().getConcurrency());
    }

    private void registerStatusGauge(MeterRegistry registry, TaskRepository repository, String name,
            TaskStatus status) {
        registry.gauge(name, repository, r -> r.countByStatus(status));
    }
}