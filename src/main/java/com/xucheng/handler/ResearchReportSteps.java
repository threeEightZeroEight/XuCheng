package com.xucheng.handler;

/**
 * Stable step keys for the {@code research_report} workflow. These keys are part of the durable
 * contract: they feed the per-step idempotency key and must not change once tasks are in flight.
 */
public final class ResearchReportSteps {

    public static final String COLLECT_SOURCES = "collect_sources";
    public static final String DRAFT_REPORT = "draft_report";
    public static final String SAVE_REPORT = "save_report";

    private ResearchReportSteps() {
    }
}