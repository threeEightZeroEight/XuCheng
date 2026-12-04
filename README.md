# 续程 · Xucheng

[![CI](https://github.com/threeEightZeroEight/XuCheng/actions/workflows/ci.yml/badge.svg)](https://github.com/threeEightZeroEight/XuCheng/actions/workflows/ci.yml)
[![Release](https://img.shields.io/badge/release-v1.0.0-blue)](https://github.com/threeEightZeroEight/XuCheng/releases)
[![License: MIT](https://img.shields.io/badge/license-MIT-green)](LICENSE)

**面向文档的持久化任务处理平台。** 上传文档 → 可恢复的多步处理管线（解析 / 切分 / 摘要 / 索引）→ 批次编排与汇总；所有任务持久化在 MySQL，由带**租约 + fencing + 检查点**的 worker 执行，具备失败重试、断点恢复、死信重放、多租户隔离与可观测能力，并配有一个赛博朋克风格的多视图控制台。

> 一句话：把"长任务 + 文档/AI 处理"从"一个 HTTP 请求跑到底"变成**可持久、可恢复、可编排、可观测**的平台。

---

## 为什么需要它

长时间的任务（文档解析、批量处理、调用模型）不适合占着 HTTP 请求直到完成；直接丢进线程池又会在进程重启、重复提交、下游超时、并发过载时丢任务、重复执行、且无法解释失败。续程把任务当**第一类持久化对象**：先落库、由后台 worker 认领执行、每步检查点、失败可解释可重放——既支撑真实业务闭环，也把 durable execution 的核心语义讲清楚。

## 能力总览

- **持久化任务引擎**：任务落库、`SELECT … FOR UPDATE SKIP LOCKED` 认领、有界 worker 池、逐步骤检查点、`lease_generation` fencing、心跳续租、过期自动恢复。
- **文档处理管线** `document_pipeline`：`extract → chunk → analyze（摘要+关键词）→ index`，崩溃可断点续跑。
- **批次与轻量 DAG**：一批文档批量处理，**全部子任务成功后**自动触发汇聚任务生成批次汇总。
- **多租户 + API Key + 配额**：租户隔离（`client_scope` / `tenant_id`），API Key 仅存哈希，按租户限流。
- **死信队列 + 批量重试**：FAILED 任务可见、可批量重放，重试生成关联子任务并保留原始失败证据。
- **可观测**：Micrometer → `/actuator/prometheus`，Prometheus + Grafana（预置概览面板），SSE 实时推送任务快照。
- **控制台**：React 18 + TypeScript + Vite，赛博朋克风多视图（概览 / 文档库 / 批次 / 死信 / 设置）。

## 界面

启动后访问 <http://localhost:8080/>，控制台包含 5 个视图：

- **概览**：队列指标卡、提交任务、任务列表 + 详情抽屉（步骤检查点 / 事件时间线 / 结果）；
- **文档库**：上传、状态/分块、一键「处理」、下载；
- **批次**：勾选文档 → 创建批次 → 进度与汇总结果；
- **死信**：FAILED 列表 + 多选批量重试；
- **设置**：切换租户 / API Key、创建租户并签发 Key。

> Grafana 概览面板：<http://localhost:3000/>（匿名 Admin）；Prometheus：<http://localhost:9090/>。

## 快速开始

### Docker（推荐，一条命令）

```bash
docker compose up --build
```

- 控制台 <http://localhost:8080/> · Grafana <http://localhost:3000/> · Prometheus <http://localhost:9090/>
- 镜像内自动构建前端；Maven 走阿里云镜像 + BuildKit 依赖缓存，首次较慢、后续很快。
- 若本机 3306 端口被占用：删掉 `docker-compose.yml` 中 `mysql` 的 `ports: "3306:3306"`（应用走内网 `mysql:3306` 即可），或改成其它端口。

### 本地开发

```bash
# 后端（默认连 localhost:3306，可用 DB_URL/DB_USER/DB_PASSWORD 覆盖）
mvn spring-boot:run -Dspring-boot.run.profiles=local

# 前端热更新（Vite :5173，已代理 /api、/actuator 到 :8080）
cd web && npm install && npm run dev

# 或：把前端产物打进 jar 再运行
./scripts/build-frontend.sh && mvn -DskipTests package
```

## 架构

```mermaid
flowchart LR
  UI[React 控制台] -->|REST / SSE| API[Spring Boot API + 鉴权/限流]
  API --> DB[(MySQL)]
  DB --> Poller[DB 队列轮询]
  Poller --> Pool[有界 Worker 池]
  Pool --> Engine[执行引擎: 租约/检查点/fencing]
  Engine --> Handlers[document_pipeline / batch_summary / research_report]
  Engine --> Outbox[Transactional Outbox → HMAC Webhook]
  Sched[恢复/批次/心跳调度] --> DB
  Engine --> Metrics[Micrometer]
  Metrics --> Prom[Prometheus] --> Graf[Grafana]
  Storage[(本地文件 / 可换 S3·MinIO)] --- Handlers
```

## 核心设计

- **至少一次 + 幂等**：worker 可能在"外部副作用已完成、检查点未提交"之间崩溃，同一步可能重跑。每个步骤用**稳定的 `business_key:stepKey`** 作为幂等键（`business_key` 跨手动重试保持不变），下游据此去重。
- **租约与 fencing**：认领时递增 `lease_generation`；所有步骤写回、进度更新、续租都带 generation 条件，旧 worker 无法覆盖新执行。
- **检查点与恢复**：每步结果落库；恢复时跳过已完成步骤。恢复器扫描租约过期的 `RUNNING` 任务退避重排或置失败。
- **Outbox**：任务终态与通知在同一事务写 outbox；投递前原子 `PENDING→PROCESSING` 并加租约，避免多实例重复投递。
- **超时**：心跳只为"当前 attempt 未超过 `maxRuntime`"的任务续租，卡死任务最终会被释放重排。
- **死信**：FAILED 任务可在 DLQ 中批量重试，生成 `parent_task_id` 关联的新任务，保留原失败记录。
- **多租户**：任务/文档/批次按租户隔离；API Key 仅存 SHA-256 哈希；按租户令牌窗口限流。

## API 一览

| 领域 | 方法与路径 | 说明 |
|---|---|---|
| 任务 | `POST /api/v1/tasks` · `GET /{id}` · `GET /tasks` · `POST /{id}/cancel` · `POST /{id}/retry` · `GET /{id}/events` · `GET /{id}/steps` | 提交(幂等)、查询、取消、重试、事件、步骤 |
| 文档 | `POST /api/v1/documents`(multipart) · `GET /documents` · `GET /{id}` · `GET /{id}/content` · `POST /{id}/process` | 上传/去重、列表、下载、触发处理 |
| 批次 | `POST /api/v1/batches` · `GET /batches` · `GET /{id}` | 创建批次、列表、进度/汇总 |
| 死信 | `GET /api/v1/dlq` · `POST /api/v1/dlq/retry` | FAILED 列表、批量重试 |
| 实时 | `GET /api/v1/tasks/stream` | SSE 任务快照 |
| 管理 | `POST /api/v1/admin/tenants` | 创建租户并签发 API Key |
| 运维 | `/actuator/health` · `/actuator/prometheus` · `/swagger-ui.html` | 健康、指标、OpenAPI |

## 文档

- [API 使用指南](API.md)（curl 示例：任务 / 文档 / 批次 / DLQ / Outbox / SSE）
- [错误码目录](ERRORS.md)
- [架构决策记录 ADR](adr/README.md)
- [CHANGELOG](CHANGELOG.md) · [CONTRIBUTING](CONTRIBUTING.md)

## 数据模型

`tasks` · `task_steps` · `task_attempts` · `task_events` · `outbox_events` · `documents` · `batches` · `batch_items` · `tenants` · `api_keys` · `simulated_reports`（模拟可去重的下游副作用），由 Flyway 管理迁移（`V1`–`V7`）。

## 配置（`xucheng.*`，均可用环境变量覆盖）

| 组 | 关键项 | 默认 |
|---|---|---|
| worker | `concurrency` / `poll-interval` / `lease-duration` / `heartbeat-interval` / `batch-size` | 4 / 500ms / 30s / 5s / 4 |
| retry | `base-delay` / `max-delay` / `default-max-attempts` / `jitter-ratio` | 1s / 60s / 3 / 0.2 |
| task | `max-payload-bytes` / `max-runtime` | 64KB / 10m |
| report | `generator`(fake/openai) / `openai.*`(key 走 `OPENAI_API_KEY`) | fake / — |
| storage | `root`(`XUCHENG_STORAGE_ROOT`) / `max-bytes` / `allowed-extensions` | `data/files` / 25MB / txt,md,… |
| auth | `enabled`(`AUTH_ENABLED`) / `rate-limit-per-second` / `bootstrap-api-key` / `key-pepper`(`AUTH_KEY_PEPPER`) / `admin-token`(`AUTH_ADMIN_TOKEN`) | false / 0 / 空 / 空 / 空 |
| cors | `allowed-origins`(`CORS_ALLOWED_ORIGINS`，默认空=仅同源) | 空 |

数据源：`DB_URL` / `DB_USER` / `DB_PASSWORD`。生产模板见 `application-prod.yml`（关闭故障注入、收敛 Actuator）。

## 测试

```bash
./mvnw verify     # 单元 + 集成(Testcontainers) + Checkstyle + JaCoCo
```

- 覆盖：状态机、退避、HMAC、游标、幂等提交、认领并发互斥、租约竞争、执行检查点、outbox 重投/DEAD、文档上传/管线、批次 DAG、多租户隔离、鉴权与限流、DLQ 批量重试、API 契约。
- 无 Docker 时可复用外部 MySQL：设置 `XUCHENG_TEST_DB_URL` 等环境变量后 `./mvnw test`。

## 目录结构

```
com.xucheng
├── api            REST 控制器 / DTO / 统一错误处理 / 管理端点
├── application    提交·查询·取消·认领·执行·文档·批次·DLQ·鉴权等用例服务
├── domain         状态机、错误码、处理器契约、领域模型
├── handler        文档管线 / 批次汇总 / 示例报告 处理器
├── persistence    JdbcTemplate 仓储与 RowMapper
├── worker         轮询·有界线程池·心跳·恢复·批次完成·执行引擎
├── outbox         transactional outbox + HMAC Webhook
├── security       租户上下文·API Key 过滤器·限流
├── stream         SSE 任务广播
├── observability  指标·traceId
├── storage        文件存储 SPI（本地，可换 S3/MinIO）
└── support        JSON·游标
web/               React + TS + Vite 控制台
docker/            Prometheus / Grafana 配置
scripts/           demo·restart-recovery·benchmark·build-frontend
```

## 局限与路线

- 单库单进程模型（可水平扩展为多 worker + 多实例，代码已用 fencing/SKIP LOCKED 兼容）；限流为单机内存实现，分布式需换 Redis。
- 真实模型为可选适配层（默认 fake），生产接入需自备 Key 与超时/重试策略。
- 计划：cron 调度、审计日志、结果向量检索、文档站、性能与混沌演练报告。

## License

MIT，见 [LICENSE](LICENSE)。