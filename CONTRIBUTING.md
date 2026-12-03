# Contributing

感谢关注续程 Xucheng。下面是本地开发、测试与提交约定。

## 环境
- JDK 21+、Maven（可用 `./mvnw`）
- Node 20+（前端 `web/`）
- Docker（本地 MySQL：`docker compose up -d mysql`）

## 构建与运行
```bash
# 后端
./mvnw spring-boot:run -Dspring-boot.run.profiles=local

# 前端（热更新，:5173，代理到 :8080）
cd web && npm install && npm run dev

# 全栈一键（含前端构建）
docker compose up --build
```

## 测试与门禁
```bash
./mvnw verify          # 单元 + 集成(Testcontainers) + Checkstyle + JaCoCo
```
- 无 Docker 时可复用外部 MySQL：设置 `XUCHENG_TEST_DB_URL` / `XUCHENG_TEST_DB_USER` / `XUCHENG_TEST_DB_PASSWORD` 后 `./mvnw test`。
- 前端构建：`cd web && npm run build`。

## 代码风格
- Java：4 空格缩进，遵循 `checkstyle.xml`（未用导入、行宽、制表符/行尾空格）；错误码与事件类型集中在 `domain/ErrorCode`、`domain/EventType`。
- 领域语义：任务状态迁移、租约 fencing、幂等键等改动需补充/更新测试。
- 前端：TypeScript 严格模式，组件放在 `web/src/components` 与 `web/src/views`。

## 分支与提交
- 分支：`main` 稳定，功能用短分支 + PR。
- 提交信息采用 Conventional Commits：`feat:` / `fix:` / `refactor:` / `test:` / `docs:` / `build:` / `ci:`。
- 提交前请确保 `./mvnw verify` 与 `cd web && npm run build` 均通过。

## 许可证
提交即表示同意以 MIT 许可证发布。