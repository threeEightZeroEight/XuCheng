# Changelog

本项目遵循 [语义化版本](https://semver.org/lang/zh-CN/)。

## Unreleased — 成熟度加固

### 测试与门禁
- CI 覆盖率门禁（JaCoCo 行覆盖 ≥60%，`-Pci`）；平台 API 契约测试（文档/批次/DLQ/Admin）与鉴权开启 E2E；前端 Playwright e2e。

### 安全
- API Key 改为 HMAC-SHA256 + 服务端 pepper；上传扩展名/大小校验；CORS 白名单；Admin token；Webhook/模型 URL scheme 校验。

### 可运维
- DEAD outbox 查看与重投接口、`xucheng.outbox.dead` 指标；Prometheus 告警规则集；生产/容器 ECS 结构化日志；Worker 优雅停机排空。

### 工程
- CycloneDX SBOM、Trivy 依赖扫描、CI 构建 Docker 镜像、tag 自动 Release。

### 文档
- 新增 API 使用指南、错误码目录、ADR；前端哈希路由（可深链/刷新保持视图）与错误边界。

## v1.0.0 — 2026-12-03

首个完整版本：从"持久化任务引擎"演进为"文档智能处理平台"。

### 新增
- 文档域：文件上传、内容哈希去重、本地存储（可替换 `FileStorage` 为 S3/MinIO）、下载。
- 文档处理管线 `document_pipeline`：解析 → 切分 → 摘要/关键词 → 索引，步骤级检查点、崩溃续跑。
- 批次与轻量 DAG：批量处理文档，全部子任务成功后自动触发 `batch_summary` 汇总。
- 多租户与安全：`tenants` / `api_keys`（仅存哈希）、租户隔离、API Key 鉴权、按租户限流。
- 死信队列与批量重试：FAILED 任务可见、可批量重放，保留原失败证据、复用业务幂等键。
- 可观测：Micrometer/Prometheus 指标、Grafana 预置面板、SSE 任务快照推送。
- 前端：React 18 + TypeScript + Vite 赛博朋克多视图控制台（概览/文档库/批次/死信/设置）。
- 工程化：Maven Wrapper、多阶段 Docker（前端构建 + 阿里云镜像 + BuildKit 缓存）、GitHub Actions、Checkstyle、JaCoCo。

### 变更
- 幂等校验纳入 `maxAttempts` / `priority`；认领按 `priority, available_at, created_at` 调度。
- 心跳只为未超 `maxRuntime` 的当前 attempt 续租。

### 修复
- 取消请求与可重试失败并发时正确收敛为 `CANCELLED`，避免卡在 `CANCEL_REQUESTED`。
- Outbox 投递前原子置 `PROCESSING` 并加租约，避免多实例重复投递。
- 手动重试并发安全（父任务行锁）并复用稳定 `business_key`，避免重复副作用。