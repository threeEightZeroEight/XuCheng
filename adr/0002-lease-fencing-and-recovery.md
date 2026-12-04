# ADR 0002：租约、Fencing 与检查点恢复

## 状态
已接受

## 背景
单库多 worker 环境下，需要保证：同一任务不会被两个 worker 同时执行；崩溃 worker 的任务能被重新接管；旧 worker 不能覆盖新执行的写回。

## 决策
- 认领：短事务内 `SELECT … FOR UPDATE SKIP LOCKED` 选取任务，切 `RUNNING`，写入 `lease_owner`、`lease_expires_at`、`heartbeat_at`，并**递增 `lease_generation`**。
- 心跳：仅续租「当前 attempt 未超过 `maxRuntime`」的任务，超时任务停止续租。
- 写回：步骤完成、进度更新、续租都带 `lease_generation` 条件（fencing），世代不匹配即放弃写入。
- 恢复：扫描 `lease_expires_at < now` 的 `RUNNING` 任务，未超尝试上限则退避重排，否则置 `FAILED`。

## 影响
- 旧 worker 无法覆盖新执行，避免脑裂写入。
- 卡死任务最终会被释放，但进程内阻塞的处理器线程无法被强制终止（适配器应自带超时）。
- 检查点落库，恢复时跳过已完成步骤，减少重复工作。