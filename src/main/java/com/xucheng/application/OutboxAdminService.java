package com.xucheng.application;

import com.xucheng.persistence.OutboxAdminRecord;
import com.xucheng.persistence.OutboxRepository;
import java.time.Clock;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * Operational access to the transactional outbox: list events by status (e.g. DEAD) and re-deliver
 * dead events back to PENDING so the dispatcher will retry them.
 */
@Service
public class OutboxAdminService {

    private final OutboxRepository outboxRepository;
    private final Clock clock;

    public OutboxAdminService(OutboxRepository outboxRepository, Clock clock) {
        this.outboxRepository = outboxRepository;
        this.clock = clock;
    }

    public List<OutboxAdminRecord> list(String status, Integer limit) {
        int pageSize = limit == null || limit < 1 ? 50 : Math.min(limit, 200);
        String effective = status == null || status.isBlank() ? "DEAD" : status.trim().toUpperCase();
        return outboxRepository.findPageByStatus(effective, pageSize);
    }

    public boolean redeliver(String id) {
        return outboxRepository.redeliver(id, clock.instant()) > 0;
    }
}