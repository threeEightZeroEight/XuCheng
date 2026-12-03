# 续程（Xucheng）

[![CI](https://github.com/threeEightZeroEight/XuCheng/actions/workflows/ci.yml/badge.svg)](https://github.com/threeEightZeroEight/XuCheng/actions/workflows/ci.yml)

> 面向 Java 后端的长任务执行与恢复服务。任务先落库，再由后台 worker 认领执行；服务重启后按租约与检查点继续，不会丢任务、不会重复创建已完成任务，并能解释每一次失败。

续程是一个**学习型项目**，用来演示持久化后台任务的核心执行语义（认领、租约、检查点、重试、恢复、幂等）。它**不是 Temporal 的替代品**，也不承诺通用的“恰好一次”执行。真实生产系统应评估成熟的 durable execution 引擎。

---

## 1. 它解决什么问题

长时间运行的 AI 或业务任务不能一直占用 HTTP 请求到执行结束。把工作直接丢进线程池，会在进程重启、重复提交、并发过载或下游超时时丢失任务、重复执行或无法解释失败原因。

续程的做法：

- 任务先写入关系数据库，HTTP 请求立即返回 `taskId`；
- 后台 worker 通过 `SELECT ... FOR UPDATE SKIP LOCKED` 认领任务并执行；
- 每一步执行结果作为**检查点**落库，恢复时跳过已完成步骤；
- 认领用租约 + `lease_generation`（fencing token）防止旧 worker 覆盖新执行；
- 失败按可重试/不可重试分类，指数退避重试，超过上限置为 `FAILED`；
- 任务状态、步骤、事件全部可查，失败原因有稳定的错误码。

AI 任务只是示例（`research_report` 工作流），运行时不依赖任何外部大模型或 API Key。

## 2. 技术栈

- Java 21（源码以 `release=21` 编译，可在更新的 LTS/JDK 上运行）
- Spring Boot 3.5、Maven
- MySQL 8.x（本地用 Docker Compose 启动）
- Spring JDBC / `JdbcTemplate`，Flyway 管理表结构
- Bean Validation、Spring Web、Spring Boot Actuator、Micrometer
- springdoc-openapi（Swagger UI）
- 前端控制台：React 18 + TypeScript + Vite（构建产物由 Spring Boot 托管）
- JUnit 5 + Testcontainers（集成测试）

> 为什么用 JDBC 而不是 ORM：队列认领需要显式掌握事务、行锁与 `SKIP LOCKED`，锁定与租约行为不应被不透明的 ORM 逻辑隐藏。

### 2.1 组件架构

```mermaid
flowchart LR
  Client[调用方] --> API[Spring Boot REST API]
  API --> DB[(MySQL)]
  DB --> Poller[DB 队列轮询器]
  Poller --> Pool[有界 Worker 池]
  Pool --> Engine[任务执行引擎 / 检查点]
  Engine --> Handler[注册的 TaskHandler]
  Handler --> Adapter[模拟 AI / 外部服务适配器]
  Pool --> DB
  Engine --> Outbox[Transactional Outbox]
  Outbox --> Webhook[HMAC Webhook]
```

### 2.2 可替换的报告生成器（可选接入真实模型）

`research_report` 通过 `ReportGenerator` 接口生成草稿，默认使用确定性的本地 fake，**无需 API Key**。如需接入真实大模型（OpenAI 兼容的 `/chat/completions`）：

```bash
export REPORT_GENERATOR=openai
export OPENAI_BASE_URL=https://api.openai.com/v1
export OPENAI_API_KEY=sk-...
export OPENAI_MODEL=gpt-4o-mini
```

真实模型只是适配层，不改变核心任务引擎；未配置 Key 时默认仍使用 fake，不影响启动与演示。

## 3. 快速开始（无需外网模型、无需 API Key）

前提：本机安装 Docker（含 Compose）与 JDK 21+、Maven。

```bash
# 1) 启动本地 MySQL
docker compose up -d

# 2) 编译并运行（默认端口 8080，默认连接 localhost:3306）
mvn spring-boot:run

# 也可以先打包再运行
# mvn -DskipTests package
# java -jar target/xucheng-0.1.0.jar
```

启动后：

- 状态控制台：<http://localhost:8080/>
- Swagger UI：<http://localhost:8080/swagger-ui.html>
- 健康检查：<http://localhost:8080/actuator/health>

默认配置连接 `localhost:3306/xucheng`（用户名/密码均为 `xucheng`），与 `docker-compose.yml` 一致。可用 `--spring.datasource.url=...` 等参数覆盖。

`local` profile 额外开启本地演示能力（故障注入、Webhook 演示接收端）：

```bash
mvn spring-boot:run -Dspring-boot.run.profiles=local
```

### 3.1 用 Docker 一键启动（含应用镜像）

```bash
docker compose up --build -d      # 构建应用镜像并启动 mysql + app
docker compose logs -f app        # 查看应用日志
docker compose down               # 停止并移除容器（数据卷保留）
```

应用容器以 `local` profile 启动并连接 compose 内的 `mysql` 服务，启动后访问 <http://localhost:8080/>。

> 构建加速：后端编译直接使用 `maven` 基础镜像自带的 Maven（不再让 Wrapper 二次下载），依赖通过 `docker/maven-settings.xml` 走阿里云镜像，并启用 BuildKit 依赖缓存（`--mount=type=cache`）。首次构建仍需下载依赖，**后续构建会明显更快**。构建日志默认可见，若卡顿可直接观察下载进度。

### 3.2 环境变量与 Profile

数据源通过环境变量注入，默认值适配本地开发：

| 变量 | 默认值 | 说明 |
|---|---|---|
| `DB_URL` | `jdbc:mysql://localhost:3306/xucheng?...` | JDBC 连接串 |
| `DB_USER` | `xucheng` | 数据库用户 |
| `DB_PASSWORD` | `xucheng` | 数据库密码 |

- 默认 / `local`：开发与演示，`local` 额外开启故障注入与演示端点。
- `prod`：生产模板（`application-prod.yml`），需显式提供 `DB_URL/DB_USER/DB_PASSWORD`，关闭故障注入、收敛 Actuator、仅保留 INFO 日志。

### 3.3 前端控制台（React + TypeScript + Vite）

前端源码位于 `web/`，是一个独立的 Vite 工程（赛博朋克风格的任务控制台）。

- 开发（热更新）：先启动后端 `mvn spring-boot:run`，再 `cd web && npm install && npm run dev`，访问 <http://localhost:5173/>（Vite 已代理 `/api`、`/actuator` 到 8080）。
- 生产构建并入 jar：`./scripts/build-frontend.sh`（构建并同步到 `src/main/resources/static/`）后 `mvn -DskipTests package`。
- 或用 Docker 一键构建：`docker compose up --build`（镜像内自动完成前端构建并打入 jar）。

> 构建产物 `src/main/resources/static/` 不入库；未构建前端时后端仍可正常提供 API，只是 `/` 无页面。

## 4. 提交、查询、取消任务

创建任务需要 `Idempotency-Key` 请求头（调用方生成的稳定唯一键）：

```bash
curl -i -X POST http://localhost:8080/api/v1/tasks \
  -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: demo-001' \
  -d '{
        "taskType": "research_report",
        "payload": {
          "topic": "Java 后端任务恢复机制",
          "sections": ["现状", "方案", "风险"]
        },
        "options": { "maxAttempts": 3, "priority": 5 }
      }'
```

- 首次创建返回 `202 Accepted`，响应含 `taskId`、`status`、`createdAt`、`statusUrl`，并带 `Location` 头；
- 相同 `Idempotency-Key` 且 payload 相同：返回 `200 OK` 与原任务，不新增任务；
- 相同 key 但 payload 不同：`409 IDEMPOTENCY_KEY_REUSED`。

> 幂等比较覆盖 `taskType + payload + maxAttempts + priority`：同 key 但改动这些业务选项也会被判为冲突。
> `options.priority` 数值越小越优先（`1` 最高）；worker 认领顺序为 `priority, available_at, created_at, id`。

查询与操作：

```bash
curl http://localhost:8080/api/v1/tasks/{taskId}                 # 单任务：状态/进度/结果/错误
curl 'http://localhost:8080/api/v1/tasks?status=RUNNING&limit=20' # 列表，游标分页
curl http://localhost:8080/api/v1/tasks/{taskId}/events          # 运行事件（倒序）
curl http://localhost:8080/api/v1/tasks/{taskId}/steps           # 步骤检查点
curl -X POST http://localhost:8080/api/v1/tasks/{taskId}/cancel  # 取消
curl -X POST http://localhost:8080/api/v1/tasks/{taskId}/retry   # 手动重试（FAILED/CANCELLED）
```

手动重试会基于原任务的输入创建一条**新任务**，通过 `parentTaskId` 关联原任务并保留其失败记录（不覆盖历史）；若已有进行中的重试子任务则直接返回该子任务。

统一错误格式：

```json
{ "error": { "code": "TASK_NOT_FOUND", "message": "...", "traceId": "..." } }
```

## 5. 演示失败、重试与进程重启恢复

一键脚本 `scripts/demo.sh` 覆盖 6 个场景（需服务以 `local` 启动）：

```bash
./scripts/demo.sh
```

它依次演示：正常执行；幂等重复提交与 payload 冲突；`commitThenTimeout`（副作用已提交但响应超时，重试凭幂等键去重）；不可重试业务错误直接 `FAILED`；检查点后模拟崩溃并由恢复器接续；取消运行中任务。

故障注入开关放在请求体的 `options.demo` 中（仅 `local` profile 生效）：

| 字段 | 作用 |
|---|---|
| `delayMs` | 在某步骤前延迟，观察并发与轮询 |
| `failBeforeEffect` | 副作用前抛可重试错误 |
| `commitThenTimeout` | 先提交副作用再抛超时；重试必须凭幂等键识别既有副作用 |
| `failPermanent` | 抛不可重试业务错误 |
| `crashAfterStep` | 步骤检查点提交后模拟进程退出，重启后跳过已完成步骤 |

真实“杀进程重启”演示：

```bash
# 一键脚本：自动起应用 -> 提交慢任务 -> kill 进程 -> 重启 -> 观察恢复
DB_URL='jdbc:mysql://localhost:3306/xucheng?...' ./scripts/restart-recovery.sh
```

脚本会把应用以较短的 `lease-duration`（默认 `6s`）启动，提交一个在 `collect_sources` 步骤延迟的任务，等它进入 `RUNNING` 后 `kill -9` 应用，再重启并轮询至终态。事件流中可见 `LEASE_EXPIRED`，任务被重新认领并继续执行。

恢复器扫描租约过期的 `RUNNING` 任务：尝试次数未用尽则退避后重新排队（`RETRY_WAIT`），否则置 `FAILED`；事件流里可见 `LEASE_EXPIRED`。

## 6. 为什么是“至少一次”，稳定幂等键解决什么、不能解决什么

队列是**至少一次**语义：worker 可能在“外部副作用已完成、但数据库检查点尚未提交”之间崩溃，因此同一步可能被再次调用。

- 每个步骤使用稳定键 `stepIdempotencyKey = taskId + ":" + stepKey`，随重试保持不变；
- 若步骤产生外部副作用，**下游/适配器必须按该键去重**，这样重复调用不会重复对外生效；
- 本项目用 `simulated_reports` 表模拟一个会去重的下游：相同幂等键再次调用返回同一 `reportId`，不会重复创建。

它**不能**保证：

- 撤销已经发生的外部副作用（取消/失败不会自动补偿已完成的下单、发信等动作）；
- 下游不配合去重时仍然幂等；
- 全局“恰好一次”。

因此项目始终强调：数据库层面保证任务认领互斥与可恢复状态；外部副作用的一次性依赖稳定幂等键 + 下游配合。

## 7. worker 如何认领、租约过期如何处理

1. worker 以小批量查询 `status IN ('QUEUED','RETRY_WAIT') AND available_at <= NOW()`；
2. 在**短事务**内用 `FOR UPDATE SKIP LOCKED` 选出任务，递增 `lease_generation`，写入 `lease_owner`、`lease_expires_at`、`heartbeat_at`，切到 `RUNNING`；
3. **事务提交后**才开始业务执行（不在持锁时调用外部服务）；
4. 执行中由心跳定期续租；步骤写回、进度更新、续租都带 `lease_generation` 条件，世代不匹配即停止写入，避免旧 worker 覆盖新执行；
5. 恢复器扫描 `lease_expires_at < NOW()` 的 `RUNNING` 任务：记录 `LEASE_EXPIRED` 事件，尝试次数未用尽则退避重排，否则 `FAILED`。

## 8. 为什么第一版不用 Redis / Kafka

MVP 用单一数据库即可获得需要的原子性与可恢复性：任务记录是权威状态，认领互斥由行锁 `SKIP LOCKED` 提供，检查点与事件同库事务提交。引入 Redis/Kafka 会增加部署与一致性成本，却解决不了本项目的核心问题。

当出现以下情况时再考虑引入：单库吞吐达到瓶颈、需要跨服务/跨团队分发、需要超大规模调度或跨地域容灾。届时也应保留数据库作为任务权威状态，消息系统只做投递加速。

## 9. 状态机

```text
QUEUED → RUNNING → SUCCEEDED
                 → RETRY_WAIT → QUEUED
                 → FAILED
                 → CANCEL_REQUESTED → CANCELLED
QUEUED → CANCELLED
```

```mermaid
stateDiagram-v2
    [*] --> QUEUED
    QUEUED --> RUNNING
    QUEUED --> CANCELLED
    RUNNING --> SUCCEEDED
    RUNNING --> RETRY_WAIT
    RUNNING --> FAILED
    RUNNING --> CANCEL_REQUESTED
    CANCEL_REQUESTED --> CANCELLED
    RETRY_WAIT --> RUNNING
    SUCCEEDED --> [*]
    FAILED --> [*]
    CANCELLED --> [*]
```

状态变更只由应用服务执行，使用条件更新或事务校验旧状态；非法的直接改状态不被允许。

## 10. 配置

主要配置项（`xucheng.*`，均有默认值与启动校验）：

```yaml
xucheng:
  worker:
    enabled: true
    concurrency: 4
    poll-interval: 500ms
    lease-duration: 30s
    heartbeat-interval: 5s   # 启动时校验必须明显小于 lease-duration
    batch-size: 4
  retry:
    base-delay: 1s
    max-delay: 60s
    default-max-attempts: 3
    jitter-ratio: 0.2
  task:
    max-payload-bytes: 65536
    max-runtime: 10m
```

## 11. 测试

```bash
# 单元测试 + 集成测试（集成测试默认用 Testcontainers 启动 MySQL，需要 Docker）
mvn test
```

若已有可用 MySQL，可复用外部库（无需 Docker），例如：

```bash
XUCHENG_TEST_DB_URL='jdbc:mysql://127.0.0.1:3306/xucheng_test?useSSL=false&allowPublicKeyRetrieval=true&connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true' \
XUCHENG_TEST_DB_USER=xucheng XUCHENG_TEST_DB_PASSWORD=xucheng \
mvn test
```

`./mvnw verify` 会额外执行 Checkstyle 静态检查并生成 JaCoCo 覆盖率报告（`target/site/jacoco/index.html`），CI 也以该命令作为门禁。

覆盖点：状态机纯逻辑、指数退避、HMAC 签名与验签、游标编解码、处理器副作用幂等、幂等提交冲突、worker 认领互斥（含多线程并发）、执行检查点与去重、租约竞争写回被拒、租约过期恢复与再次认领、outbox 投递失败重投/DEAD、REST API 契约。

### 11.1 本地并发基准（演示数据）

单机、MySQL 8、`worker.concurrency=8`、`poll-interval=200ms`、每个任务 3 步的本地环境下实测（仅供演示，不代表生产 SLA）：

| 任务数 | 提交耗时 | 全部完成耗时 | 吞吐 |
|---|---|---|---|
| 200 | 0.62s | 10.28s | ~19.5 任务/秒 |
| 500 | 0.60s | 25.92s | ~19.3 任务/秒 |

可用 `N=200 ./scripts/benchmark.sh` 复现（需先启动服务）。

## 12. 项目结构

```
com.xucheng
├── api             REST 控制器、DTO、统一错误处理、本地演示端点
├── application     提交/查询/取消/认领/执行编排等用例服务
├── domain          状态机、错误分类、处理器契约、上下文
├── handler         示例 research_report 处理器与可替换 ReportGenerator
├── persistence     JdbcTemplate Repository、RowMapper
├── worker          轮询、有界线程池、心跳、恢复、执行引擎
├── outbox          transactional outbox、HMAC Webhook
├── observability   指标、traceId 关联
└── support         JSON、游标等工具
```

前端工程：`web/`（React 18 + TypeScript + Vite，构建产物输出到 `src/main/resources/static/`）。

数据库表：`tasks`、`task_steps`、`task_attempts`、`task_events`、`outbox_events`、`simulated_reports`（模拟下游副作用）。

## 13. 安全与边界

- 示例 API **无身份验证**，仅限本地开发；对外部署必须自行加认证与反向代理 TLS。
- 默认只监听开发地址；`local` profile 的故障注入与演示端点不应暴露到公网。
- 日志与事件按字段白名单写入，不记录完整 payload、Authorization、API Key 或模型密钥。
- `payload` 大小、字符串长度、步骤数量、任务运行时间均受限。

## 14. 已知限制与后续演进

当前限制：

- 单库单应用实例模型；未做多租户与 RBAC。
- 取消只保证在步骤边界生效，无法强制打断进行中的阻塞调用（适配器应自带超时）。
- 不实现自动数据清理；如需保留策略应先归档/软删除并说明不可逆影响。
- 不承诺“恰好一次”；外部副作用的一次性依赖下游按幂等键去重。

后续可做：


- 多队列/优先级与按任务类型的并发配额；
- Redis/Kafka 作为投递加速层（数据库仍为权威状态）；
- 扩展更多示例任务处理器与队列配额；
- 提供与成熟 durable execution 引擎的对照说明。

---

如需从零复现演示：`docker compose up -d` → `mvn spring-boot:run -Dspring-boot.run.profiles=local` → `./scripts/demo.sh`。