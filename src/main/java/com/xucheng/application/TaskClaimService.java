package com.xucheng.application;

import com.xucheng.config.XuchengProperties;
import com.xucheng.domain.ClaimedTask;
import com.xucheng.domain.EventType;
import com.xucheng.domain.TaskRecord;
import com.xucheng.domain.TaskStatus;
import com.xucheng.persistence.TaskAttemptRepository;
import com.xucheng.persistence.TaskEventRepository;
import com.xucheng.persistence.TaskRepository;
import com.xucheng.support.JsonSupport;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TaskClaimService {

    private final TaskRepository taskRepository;
    private final TaskAttemptRepository attemptRepository;
    private final TaskEventRepository eventRepository;
    private final XuchengProperties properties;
    private final JsonSupport json;
    private final Clock clock;

    public TaskClaimService(TaskRepository taskRepository, TaskAttemptRepository attemptRepository,
            TaskEventRepository eventRepository, XuchengProperties properties, JsonSupport json, Clock clock) {
        this.taskRepository = taskRepository;
        this.attemptRepository = attemptRepository;
        this.eventRepository = eventRepository;
        this.properties = properties;
        this.json = json;
        this.clock = clock;
    }

    /**
     * Claims up to {@code limit} runnable tasks inside a single short transaction using
     * {@code SELECT ... FOR UPDATE SKIP LOCKED}. Each claim increments the fencing token
     * ({@code lease_generation}) so a stale worker can never overwrite a newer execution.
     */
    @Transactional
    public List<ClaimedTask> claim(String workerId, int limit) {
        List<TaskRecord> candidates = taskRepository.lockClaimableBatch(limit);
        Instant now = clock.instant();
        Instant expiresAt = now.plus(properties.getWorker().getLeaseDuration());
        List<ClaimedTask> claimed = new ArrayList<>(candidates.size());
        for (TaskRecord candidate : candidates) {
            long generation = candidate.leaseGeneration() + 1;
            int attemptNo = candidate.attemptCount() + 1;
            int updated = taskRepository.markClaimed(candidate.id(), workerId, generation, expiresAt, now);
            if (updated == 0) {
                continue;
            }
            String attemptId = UUID.randomUUID().toString();
            attemptRepository.start(attemptId, candidate.id(), attemptNo, workerId, generation,
                    TaskStatus.RUNNING.name(), now);
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("attemptNo", attemptNo);
            detail.put("workerId", workerId);
            eventRepository.append(candidate.id(), attemptId, EventType.TASK_CLAIMED, candidate.status(),
                    TaskStatus.RUNNING, json.toJson(detail), now);
            TaskRecord fresh = taskRepository.findById(candidate.id()).orElse(candidate);
            claimed.add(new ClaimedTask(fresh, generation, attemptId, attemptNo));
        }
        return claimed;
    }
}