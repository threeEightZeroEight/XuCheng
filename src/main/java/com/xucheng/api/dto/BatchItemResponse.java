package com.xucheng.api.dto;

public record BatchItemResponse(String documentId, String taskId, String taskStatus, String documentStatus) {
}