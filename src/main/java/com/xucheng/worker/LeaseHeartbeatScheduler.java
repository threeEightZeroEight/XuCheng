package com.xucheng.worker;

import com.xucheng.config.XuchengProperties;
import com.xucheng.persistence.TaskRepository;
import java.time.Clock;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Periodically extends the leases held by this worker so long-running steps are not reclaimed.
 * Recovery only touches tasks whose {@code lease_expires_at} has already passed, so a live
 * heartbeat naturally protects in-flight work.
 */
@Component
@ConditionalOnProperty(name = "xucheng.worker.enabled", havingValue = "true", matchIfMissing = true)
public class LeaseHeartbeatScheduler {

    private static final Logger log = LoggerFactory.getLogger(LeaseHeartbeatScheduler.class);

    private final TaskRepository taskRepository;
    private final XuchengProperties properties;
    private final WorkerIdentity identity;
    private final Clock clock;

    public LeaseHeartbeatScheduler(TaskRepository taskRepository, XuchengProperties properties,
            WorkerIdentity identity, Clock clock) {
        this.taskRepository = taskRepository;
        this.properties = properties;
        this.identity = identity;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${xucheng.worker.heartbeat-interval:5s}")
    public void renewLeases() {
        Instant now = clock.instant();
        Instant expiresAt = now.plus(properties.getWorker().getLeaseDuration());
        int renewed = taskRepository.renewLeasesWithinRuntime(identity.id(), expiresAt, now,
                now.minus(properties.getTask().getMaxRuntime()));
        if (renewed > 0) {
            log.debug("Renewed {} lease(s) for worker {}", renewed, identity.id());
        }
    }
}