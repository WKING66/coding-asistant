# 第一版验收记录

> 技术验收日期：2026-09-20
> 状态：技术验收通过，等待产品验收

## 1. 验收环境

- 本地：Windows 11、JDK 21、Maven 3.9、Node.js 22、pnpm 10。
- 部署：Ubuntu 22.04、Docker Engine 27.3、Docker Compose 2.29。
- 服务：Nginx、Java 后端、MySQL 8.4、Redis 7.4、隔离 Runner。
- MySQL、Redis、Java 后端和 Runner 均未映射宿主机端口；仅 Web 网关对局域网开放。

## 2. 自动化验证

| 范围 | 命令 | 结果 |
| --- | --- | --- |
| 后端 | `mvn test` | 15 项测试通过 |
| 前端 | `pnpm test` | 1 项流式协议测试通过 |
| 前端 | `pnpm build` | 类型检查和生产构建通过 |
| Runner | `python -m unittest -v runner/test_runner.py` | 3 项运行规格测试通过 |
| Compose | `docker compose --env-file .env.example config --quiet` | 配置校验通过 |
| 依赖 | `pnpm audit --prod --audit-level high --registry=https://registry.npmjs.org` | 未发现已知漏洞 |

## 3. Linux 端到端验证

- 五个 Compose 服务均启动，MySQL、Redis、Runner 和 Java 后端健康检查通过。
- 局域网访问首页及 `/api/system/health` 均返回 HTTP 200。
- 数据库初始管理员可使用邮箱和密码登录，Sa-Token 鉴权及 `/api/auth/me` 通过；首次登录标记为必须修改密码。
- Python、JavaScript、Java 原始助手代码块经 Java API 和 Runner 执行，均返回 `SUCCEEDED` 和预期标准输出。
- 请求额外携带伪造的 `code` 字段时，运行结果仍来自数据库中的原始助手代码块。
- Runner 独立验证了禁网、8 秒超时、1 MB 输出限制、非 root、只读文件系统及容器清理。

## 4. 安全检查

- Git 不跟踪 `.env`、本地/生产管理员 SQL、证书、构建产物或管理员凭据。
- 模型 API Key 使用 AES-GCM 密文保存，查询接口只返回脱敏状态。
- 运行接口不接收源代码、镜像或命令，只接收消息 ID 和代码块序号。
- Runner 不映射宿主机端口，只有 Runner 挂载 Docker Socket，并使用独立 Token。
- 事务方法统一声明 `rollbackFor = Exception.class`；列表分页使用 MyBatis-Plus 分页插件。

## 5. 需要部署方补充的外部配置

- 当前验收环境未提供真实 SMTP 账号，因此邮件发送到公网邮箱尚未做真实投递测试。配置 `MAIL_*` 后应按 `POST /api/auth/email-code`、注册、登录顺序完成一次验收。
- 当前验收环境未配置付费模型 API Key。模型配置、加密、连接测试和流式协议已有自动化及接口验证；上线前需使用目标模型执行一次真实流式对话。
- 正式公网发布前需要配置域名、HTTPS 证书和防火墙，只开放 80/443。

以上项目属于外部凭据和基础设施验收，不影响第一版代码与部署交付完成。
