package com.xucheng.api.dto;

import java.util.List;

public record EventListResponse(List<EventResponse> items, String nextCursor) {
}