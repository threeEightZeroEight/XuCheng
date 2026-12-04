# 错误码目录

统一响应体：`{ "error": { "code", "message", "traceId" } }`。以下为 `domain/ErrorCode` 中的稳定错误码。

## 客户端 / 通用

| code | HTTP | 含义 |
|---|---|---|
| `VALIDATION_ERROR` | 400 | 请求参数/请求体校验失败（含缺 `Idempotency-Key`、上传类型/大小不合法等） |
| `UNAUTHORIZED` | 401 | 缺少或非法 API Key（开启鉴权时） |
| `RATE_LIMITED` | 429 | 超出该租户的速率限制 |
| `IDEMPOTENCY_KEY_REUSED` | 409 | 相同 `Idempotency-Key` 但 payload/options 不同 |
| `TASK_NOT_FOUND` | 404 | 任务不存在 |
| `TASK_NOT_RETRYABLE` | 409 | 任务非 FAILED/CANCELLED，不能手动重试 |
| `DOCUMENT_NOT_FOUND` | 404 | 文档不存在 |
| `BATCH_NOT_FOUND` | 404 | 批次不存在 |
| `INTERNAL_ERROR` | 500 | 未预期服务端错误（不会泄露细节，附 `traceId`） |

## 任务执行（写入任务 `errorCode` / 事件）

| code | 分类 | 含义 |
|---|---|---|
| `INVALID_PAYLOAD` | 不可重试 | 任务输入不合法（如缺少 `documentId`、文档无可抽取文本） |
| `UNKNOWN_TASK_TYPE` | 不可重试 | 未注册的任务类型 |
| `UNKNOWN_STEP` | 不可重试 | 处理器返回了未知步骤 |
| `BUSINESS_RULE_REJECTED` | 不可重试 | 业务规则拒绝 |
| `DOWNSTREAM_TIMEOUT` | 可重试 | 下游超时（演示：副作用提交后超时） |
| `WORKER_ERROR` | 可重试 | 执行期意外错误（如读存储失败） |
| `WORKER_LEASE_EXPIRED` | — | worker 租约过期被恢复器回收 |
| `SIMULATED_CRASH` | — | 演示用：检查点后模拟崩溃 |

> 可重试错误按指数退避重新调度，直到 `maxAttempts` 用尽后任务置 `FAILED`（进入 DLQ 可手动重试）。`traceId` 与日志中的 `traceId` 对应，便于定位。