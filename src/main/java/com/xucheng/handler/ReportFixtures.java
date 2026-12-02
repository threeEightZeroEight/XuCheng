package com.xucheng.handler;

import java.util.List;

/**
 * Local, deterministic fixture data for the demo workflow. No network access is required.
 */
final class ReportFixtures {

    private ReportFixtures() {
    }

    static List<ResearchSource> sourcesFor(String topic) {
        String subject = (topic == null || topic.isBlank()) ? "目标主题" : topic;
        return List.of(
                new ResearchSource("src-local-1",
                        "内部资料：持久化任务队列综述",
                        "围绕「" + subject + "」整理了数据库队列、任务认领和状态机的基本模式。"),
                new ResearchSource("src-local-2",
                        "内部资料：失败与重试实践",
                        "总结了可重试与不可重试错误的分类方式，以及指数退避与最大尝试次数的取舍。"),
                new ResearchSource("src-local-3",
                        "内部资料：恢复与幂等边界",
                        "说明了至少一次语义下，稳定幂等键如何避免外部副作用被重复执行。"));
    }
}