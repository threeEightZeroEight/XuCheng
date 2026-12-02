package com.xucheng.api.dto;

import java.time.Instant;

public record EventResponse(
        long id,
        String type,
        String fromStatus,
        String toStatus,
        Object detail,
        Instant occurredAt) {
}