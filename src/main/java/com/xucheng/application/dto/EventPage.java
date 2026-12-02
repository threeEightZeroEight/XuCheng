package com.xucheng.application.dto;

import com.xucheng.domain.TaskEventRecord;
import java.util.List;

public record EventPage(List<TaskEventRecord> items, String nextCursor) {
}