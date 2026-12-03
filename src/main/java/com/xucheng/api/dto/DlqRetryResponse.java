package com.xucheng.api.dto;

import java.util.List;

public record DlqRetryResponse(List<Item> results, int retried, int skipped) {

    public record Item(String taskId, String status, String newTaskId, String reason) {
    }
}