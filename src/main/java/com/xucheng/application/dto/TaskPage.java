package com.xucheng.application.dto;

import com.xucheng.domain.TaskRecord;
import java.util.List;

public record TaskPage(List<TaskRecord> items, String nextCursor) {
}