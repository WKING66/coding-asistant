# Coding Assistant

一个基于 Spring AI 和 Vue 3 的多用户 AI 编程助手。

## 项目结构

```text
server/          Java 后端
web/             Vue 3 前端
deploy/mysql/    MySQL 初始化脚本
docs/            需求与开发文档
```

## 本地开发

1. 复制 `.env.example` 为 `.env` 并修改密码。
2. 启动基础设施：`docker compose up -d mysql redis`。
3. 后端：`cd server && mvn spring-boot:run`。
4. 前端：`cd web && pnpm install && pnpm dev`。

详细说明见 [开发文档](docs/development.md)。
