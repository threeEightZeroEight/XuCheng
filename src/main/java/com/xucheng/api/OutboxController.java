package com.xucheng.api;

import com.xucheng.api.dto.OutboxResponse;
import com.xucheng.application.OutboxAdminService;
import com.xucheng.persistence.OutboxAdminRecord;
import java.util.List;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/outbox")
public class OutboxController {

    private final OutboxAdminService outboxAdminService;

    public OutboxController(OutboxAdminService outboxAdminService) {
        this.outboxAdminService = outboxAdminService;
    }

    @GetMapping
    public List<OutboxResponse> list(
            @RequestParam(required = false, defaultValue = "DEAD") String status,
            @RequestParam(required = false, defaultValue = "50") Integer limit) {
        return outboxAdminService.list(status, limit).stream()
                .map(this::toResponse)
                .toList();
    }

    @PostMapping("/{id}/redeliver")
    public ResponseEntity<Map<String, Object>> redeliver(@PathVariable String id) {
        boolean redelivered = outboxAdminService.redeliver(id);
        if (!redelivered) {
            return ResponseEntity.status(404)
                    .body(Map.of("error", Map.of("code", "OUTBOX_NOT_FOUND",
                            "message", "outbox event not found or not in DEAD status")));
        }
        return ResponseEntity.status(202).body(Map.of("status", "PENDING", "id", id));
    }

    private OutboxResponse toResponse(OutboxAdminRecord record) {
        return new OutboxResponse(record.id(), record.aggregateId(), record.eventType(), record.status(),
                record.attemptCount(), record.availableAt(), record.lastError());
    }
}