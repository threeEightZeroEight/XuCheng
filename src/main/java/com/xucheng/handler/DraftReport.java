package com.xucheng.handler;

import java.util.List;

public record DraftReport(String title, List<ReportSection> sections) {
}