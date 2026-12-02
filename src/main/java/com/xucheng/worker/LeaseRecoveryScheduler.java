package com.xucheng.worker;

import com.xucheng.application.RetryPolicy;
import com.xucheng.domain.EventType;
import com.xucheng.domain.TaskRecord;
import com.xucheng.domain.TaskStatus;
import com.xucheng.persistence.TaskEventRepository;
import com.xucheng.persistence.TaskRepository;
import com.xucheng.support.JsonSupport;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Scans for {@code RUNNING} tasks whose lease has expired (e.g. a crashed worker) and recovers
 * them: reschedule with backoff while attempts remain, otherwise fail the task.
 */
@Component
@ConditionalOnProperty(name = "xucheng.worker.enabled", havingValue = "true", matchIfMissing = true)
public class LeaseRecoveryScheduler {

    private static final Logger log = LoggerFactory.getLogger(LeaseRecoveryScheduler.class);
    private static final int SCAN_LIMIT = 32;

    private final TaskRepository taskRepository;
    private final TaskEventRepository eventRepository;
    private final RetryPolicy retryPolicy;
    private final JsonSupport json;
    private final Clock clock;

    public LeaseRecoveryScheduler(TaskRepository taskRepository, TaskEventRepository eventRepository,
            RetryPolicy retryPolicy, JsonSupport json, Clock clock) {
        this.taskRepository = taskRepository;
        this.eventRepository = eventRepository;
        this.retryPolicy = retryPolicy;
        this.json = json;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${xucheng.worker.poll-interval:500ms}")
    public void recoverExpiredLeases() {
        Instant now = clock.instant();
        List<TaskRecord> expired = taskRepository.findExpiredLeases(now, SCAN_LIMIT);
        for (TaskRecord task : expired) {
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("leaseOwner", task.leaseOwner());
            detail.put("attemptCount", task.attemptCount());
            if (task.attemptCount() < task.maxAttempts()) {
                Duration delay = retryPolicy.delayFor(Math.max(1, task.attemptCount()));
                Instant availableAt = now.plus(delay);
                int updated = taskRepository.expireLeaseToRetry(task.id(), task.leaseGeneration(), availableAt, now);
                if (updated > 0) {
                    eventRepository.append(task.id(), null, EventType.LEASE_EXPIRED, TaskStatus.RUNNING,
                            TaskStatus.RETRY_WAIT, json.toJson(detail), now);
                    log.warn("Recovered expired lease for task {}; rescheduled at {}", task.id(), availableAt);
                }
            } else {
                int updated = taskRepository.expireLeaseToFailed(task.id(), task.leaseGeneration(), now);
                if (updated > 0) {
                    eventRepository.append(task.id(), null, EventType.LEASE_EXPIRED, TaskStatus.RUNNING,
                            TaskStatus.FAILED, json.toJson(detail), now);
                    log.warn("Recovered expired lease for task {}; attempts exhausted -> FAILED", task.id());
                }
            }
        }
    }
}