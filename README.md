# Coding Assistant

一个基于 Spring AI 和 Vue 3 的多用户 AI 编程助手。

## 项目结构

```text
server/          Java 后端
web/             Vue 3 前端
runner/          内网 Docker 代码运行器
deploy/mysql/    MySQL 初始化脚本
docs/            需求与开发文档
```

## 本地开发

1. 在本机安装并启动 MySQL 8 和 Redis（本地兼容 Redis 3.2+，生产环境使用 Redis 7.4）。
2. 使用 MySQL 管理员账号执行 `deploy/mysql/init.sql`。
3. 复制 `deploy/mysql/local-data.example.sql` 为被 Git 忽略的 `local-data.sql`，填入本地数据库密码、管理员邮箱和 BCrypt 密码哈希后执行。
4. 在 IDE 运行配置或终端中设置 `MYSQL_PASSWORD`；Redis 启用密码时再设置 `REDIS_PASSWORD`。需要测试邮箱注册时，再配置标准的 `SPRING_MAIL_*` 环境变量。开发环境默认启用 `dev` profile。
5. 需要运行 AI 代码时，通过 SSH 隧道把虚拟机 Runner 转发到本机 `9130`，并以环境变量注入对应 `RUNNER_TOKEN`；Windows 不启动 Docker，具体命令见开发文档。
6. 后端：`cd server && mvn spring-boot:run`。
7. 前端：`cd web && pnpm install && pnpm dev`。

仓库不保存任何可登录的管理员凭据。`local-data.sql` 仅用于本地开发，生产部署不得执行或复用。

生产环境必须设置 `SPRING_PROFILES_ACTIVE=prod`，数据库和 Redis 连接信息全部通过环境变量注入；缺少必需变量时应用将拒绝启动。

详细说明见[架构总览](docs/architecture.md)、[变更与交接说明](docs/handover.md)、[需求文档](docs/requirements.md)、[开发文档](docs/development.md)、[Swagger 接口文档](docs/api.md)、[生产部署文档](docs/deployment.md)、[第一版验收记录](docs/acceptance.md)、[任务排期表](docs/roadmap.md)和[第二阶段建议计划](docs/phase-2-plan.md)。
