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
| 后端 | `mvn test` | 17 项测试通过 |
| 前端 | `pnpm test` | 3 项流式协议与打字机测试通过 |
| 前端 | `pnpm build` | 类型检查和生产构建通过 |
| Runner | `python -m unittest -v runner/test_runner.py` | 3 项运行规格测试通过 |
| Compose | `docker compose --env-file .env.example config --quiet` | 配置校验通过 |
| 依赖 | `pnpm audit --prod --audit-level high --registry=https://registry.npmjs.org` | 未发现已知漏洞 |

> 本节保留第一版验收时的原始记录。Runner 其后已由 Python 重构为 Java（`mvn -f runner/pom.xml test`），
> 当前命令与配置说明见[开发文档](development.md)第 9、14 节。

### Windows 本地交互回归

- 登录、注册、普通用户修改密码入口和用户中心抽屉均通过浏览器实测，退出入口可见且调用统一认证 Store。
- 真实模型长回复使用打字机增量显示，生成光标位于文本末尾，消息区保持跟随底部；用户主动向上浏览时可暂停跟随并一键返回底部。
- Windows 不启动 Docker；本地 Java 通过 SSH 隧道调用虚拟机 Runner，AI 原始 Java、Python、JavaScript 代码块均执行为 `SUCCEEDED` 并返回预期输出。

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

## 5. 外部服务真实链路验证

- 已使用 QQ SMTP 465/SSL 向外部邮箱发送验证码，并完成普通用户注册和登录。账号与授权码仅保存在被 Git 忽略的本地配置中。
- 已使用管理端保存并启用的 DeepSeek 服务商及模型配置完成真实 SSE 对话，依次收到 `meta`、`delta`、`done` 事件，消息持久化正常。
- 已增加 SSE 异步二次分派回归测试，确保初始 HTTP 请求必须通过 Sa-Token 鉴权，异步分派不会因线程上下文变化重复鉴权。
- 正式公网发布前需要配置域名、HTTPS 证书和防火墙，只开放 80/443。

外部服务凭据仍由各部署环境单独注入，不进入 Git 仓库。
