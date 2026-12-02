package com.xucheng.api.dto;

import java.util.List;

public record TaskListResponse(List<TaskSummary> items, String nextCursor) {
}