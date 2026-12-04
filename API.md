# API 使用指南

默认地址 `http://localhost:8080`，交互式文档见 `/swagger-ui.html`，规格 `/v3/api-docs`。

## 鉴权与租户

- 本地默认关闭鉴权：可用 `X-Tenant` 头切分租户（缺省 `default`）。
- 生产建议开启鉴权（`AUTH_ENABLED=true`）：`/api/**` 需携带 `X-API-Key: xk_...`（或 `Authorization: Bearer xk_...`）；租户由 Key 决定，忽略 `X-Tenant`。
- 创建租户（返回一次性 API Key）：`POST /api/v1/admin/tenants`（开启鉴权时用 bootstrap key 调用；如设置 `AUTH_ADMIN_TOKEN` 还需 `X-Admin-Token`）。

## 统一错误格式

```json
{ "error": { "code": "TASK_NOT_FOUND", "message": "...", "traceId": "..." } }
```

错误码清单见 [ERRORS.md](ERRORS.md)。

## 任务

```bash
# 提交（幂等：同一 Idempotency-Key + 相同 payload/options 复用同一任务）
curl -X POST http://localhost:8080/api/v1/tasks \
  -H 'Content-Type: application/json' -H 'Idempotency-Key: demo-1' \
  -d '{"taskType":"research_report","payload":{"topic":"恢复机制","sections":["现状"]},"options":{"maxAttempts":3,"priority":5}}'

curl http://localhost:8080/api/v1/tasks/{taskId}            # 详情（进度/结果/错误）
curl 'http://localhost:8080/api/v1/tasks?status=RUNNING&limit=20'   # 列表（游标分页）
curl http://localhost:8080/api/v1/tasks/{taskId}/steps      # 步骤检查点
curl http://localhost:8080/api/v1/tasks/{taskId}/events     # 事件时间线
curl -X POST http://localhost:8080/api/v1/tasks/{taskId}/cancel
curl -X POST http://localhost:8080/api/v1/tasks/{taskId}/retry   # 手动重试（创建关联子任务）
```

## 文档

```bash
curl -F "file=@./doc.md;type=text/markdown" http://localhost:8080/api/v1/documents   # 上传（去重）
curl http://localhost:8080/api/v1/documents                                         # 列表
curl http://localhost:8080/api/v1/documents/{id}                                    # 详情（含处理结果）
curl http://localhost:8080/api/v1/documents/{id}/content                            # 下载
curl -X POST http://localhost:8080/api/v1/documents/{id}/process                    # 触发 document_pipeline
```
上传限制：扩展名白名单（`txt/md/markdown/csv/json/log`，可配）、最大 25MB（可配）。

## 批次

```bash
curl -X POST http://localhost:8080/api/v1/batches \
  -H 'Content-Type: application/json' \
  -d '{"name":"batch-1","documentIds":["<id1>","<id2>"]}'
curl http://localhost:8080/api/v1/batches          # 列表
curl http://localhost:8080/api/v1/batches/{id}      # 进度/汇总（全部子任务成功后自动汇总）
```

## 死信（DLQ）

```bash
curl http://localhost:8080/api/v1/dlq               # FAILED 任务
curl -X POST http://localhost:8080/api/v1/dlq/retry \
  -H 'Content-Type: application/json' -d '{"taskIds":["<id1>","<id2>"]}'
```

## Outbox（运维）

```bash
curl 'http://localhost:8080/api/v1/outbox?status=DEAD'
curl -X POST http://localhost:8080/api/v1/outbox/{id}/redeliver   # DEAD 事件重投
```

## 实时

```bash
curl -N http://localhost:8080/api/v1/tasks/stream   # SSE，每 2s 推送租户任务快照
```

## 分页

列表使用不透明游标：响应 `nextCursor` 非空时，把它作为 `cursor` 参数请求下一页（勿解析其内容）。