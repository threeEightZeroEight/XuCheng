package com.xucheng.api.dto;

import java.util.List;

public record DocumentListResponse(List<DocumentResponse> items, String nextCursor) {
}