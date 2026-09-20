# AI 编程助手开发文档

> 状态：第一版已实现，待产品验收
> 文档版本：1.1
> 外部同步：已建立飞书项目知识库

## 1. 技术栈

### 后端

- Java 21
- Spring Boot 4.1.x
- Spring AI 2.0.x
- Spring MVC + WebClient/Reactor
- Sa-Token 1.45 + Redis（兼容本地 Redis 3.2+，生产环境使用 Redis 7.4）
- MyBatis-Plus
- MySQL 8
- Maven

### 前端

- Vue 3 + TypeScript + Vite
- Vue Router + Pinia
- Tailwind CSS
- Element Plus
- markdown-it + highlight.js + DOMPurify
- 原生 Fetch、ReadableStream 和 SSE
- pnpm

### 部署

- Docker Compose
- Nginx
- Linux Docker Runner

## 2. 仓库结构

```text
.
├── server/                 Spring Boot 后端
├── web/                    Vue 前端
├── deploy/
│   └── mysql/              初始化及升级 SQL
├── docs/
│   ├── requirements.md
│   ├── development.md
│   ├── api.md
│   ├── roadmap.md
│   ├── acceptance.md
│   └── phase-2-plan.md
├── docker-compose.yml
└── .env.example
```

采用单仓库管理前后端。当前不拆微服务；代码 Runner 保持清晰边界，生产部署时可独立运行。

## 3. 后端模块

后端按单体三层架构分包，不建立无实际用途的多模块 Maven 工程：

```text
com.codingassistant
├── controller       HTTP 接口与参数校验
├── service          业务接口
│   └── impl         业务实现
├── mapper           MyBatis-Plus 数据访问
├── entity           数据库实体
├── config           框架与安全配置
├── common           统一响应和异常处理
└── util             密码哈希、密钥加解密等工具
```

项目采用单体三层架构：Controller 只处理协议和校验，Service/ServiceImpl 承载业务规则，Mapper 作为数据访问层，Entity 对应数据库表；不再按业务功能拆顶级包。

## 4. 前端结构

```text
src/
├── api/             统一 HTTP、SSE 和业务 API
├── components/      可复用组件
├── layouts/         ChatLayout、AdminLayout、PublicLayout
├── router/          路由与导航守卫
├── stores/          auth、chat
├── styles/          Tailwind、主题和 Markdown
├── types/           API 数据类型
└── views/           页面
```

Tailwind 负责布局和视觉，Element Plus 只负责复杂交互组件。禁止在页面组件中直接调用 `fetch`。

## 5. API 约定

已实现接口由 Swagger 自动生成，完整用途、示例和错误码见 [API 接口文档](api.md)。本节保留整体协议约定。

- 基础路径：`/api`
- JSON 响应：`application/json`
- 流式响应：`text/event-stream`
- 时间：ISO 8601，后端统一使用 UTC 存储。
- 普通成功响应：`{ "code": 0, "message": "ok", "data": ... }`
- 业务错误使用稳定错误码，HTTP 状态码表达认证、权限、参数和服务端错误。
- Token 请求头：`Authorization: Bearer <token>`。

认证接口字段：

- 发送注册验证码：`POST /api/auth/email-code`，请求体为 `{ "email": "..." }`。
- 注册：`POST /api/auth/register`，请求体为 `{ "email": "...", "password": "...", "code": "..." }`。
- 登录：`POST /api/auth/login`，请求体仅为 `{ "email": "...", "password": "..." }`，不使用验证码。

流式聊天事件：

```text
event: meta
data: {"conversationId":1,"userMessageId":1,"assistantMessageId":2,"model":"GPT"}

event: delta
data: {"content":"..."}

event: done
data: {"messageId":1}

event: error
data: {"messageId":2,"message":"模型生成失败，请稍后重试"}
```

前端使用 `AbortController` 停止生成，后端在连接取消后向上游传播取消信号。

## 6. 认证与授权

- Sa-Token 使用 Redis DAO 保存会话。
- SSE 的初始请求正常执行 Sa-Token 鉴权；Servlet `ASYNC` 二次分派跳过重复鉴权，避免异步线程缺少请求上下文导致流中断。
- 注册接口固定创建 `USER`，不绑定客户端提交的角色。
- 初始管理员由被 Git 忽略的数据库私有种子 SQL 写入，首次登录后必须修改密码。
- 密码通过 BCrypt 保存。
- 普通接口全局校验登录；管理接口额外校验 `ADMIN` 角色。
- 路由守卫只改善前端体验，不能替代后端授权。

## 7. AI 模型接入

使用 Spring AI 统一模型抽象。模型配置从 MySQL 读取，每次请求按当前配置创建运行时客户端，确保启停、密钥和参数修改立即生效；确认客户端创建成为性能瓶颈后再引入有失效策略的缓存。

第一版实现：

- OpenAI-compatible：Base URL、API Key、模型名可配置。
- Ollama：Base URL 和模型名可配置。
- 使用流式 ChatModel 返回增量内容。
- 完整历史持久化在 MySQL；发送给模型的上下文按消息窗口裁剪，不把 Redis 当作历史事实来源。

## 8. 数据库

当前不使用 Flyway。全新环境执行 `deploy/mysql/init.sql`，该脚本负责创建并切换到 `coding_assistant` 数据库以及创建表；已有环境的变更 SQL 放在 `deploy/mysql/upgrade/` 并由发布步骤显式执行。

本地开发复制 `deploy/mysql/local-data.example.sql` 为被 Git 忽略的 `local-data.sql`，填入本地数据库密码、管理员邮箱和 BCrypt 密码哈希后执行。初始管理员通过 `must_change_password` 强制首次登录修改密码。仓库不保存可用凭据。

生产部署只自动执行 `init.sql`。部署人员需要另行执行被 Git 忽略的 `production-admin.sql`，写入真实管理员邮箱和部署专用 BCrypt 密码哈希；不得复用本地凭据。

限制：Docker 初始化脚本只对空数据目录执行，不能升级已有数据库。出现第二套长期环境或首次正式表结构升级时重新评估 Flyway。

核心表：

- `app_user`
- `conversation`
- `chat_message`
- `model_provider`
- `model_config`
- `code_execution`
- `system_config`

所有业务表使用逻辑删除时必须明确查询条件；密钥字段仅保存密文。

## 9. 代码执行安全

执行请求格式：

```json
{
  "messageId": 123,
  "codeBlockIndex": 0
}
```

服务端从已完成的助手消息重新提取代码，映射到受信任的语言规格。请求不得携带源代码、Docker 镜像或命令。

Runner 最低限制：

- `--network none`
- 非 root 用户
- 只读根文件系统
- 临时 `tmpfs`
- CPU、内存、PID、时间和输出限制
- 丢弃 Linux capabilities
- 每次执行新建并销毁容器

生产环境不得把 Docker Socket 暴露给公网服务容器。

当前实现中，Java 业务服务仅连接内网 Runner HTTP 接口；只有 Runner 容器挂载 Docker Socket。Runner 不映射宿主机端口，且要求独立 Token。它使用硬编码运行规格，源码通过标准输入传入，不拼接到 Docker 命令参数。

默认限制：单次 8 秒、0.5 CPU、256 MB 内存、64 PID、总输出 1 MB，最多同时运行 2 个容器。可通过 Runner 环境变量调整超时、输出和并发上限，不允许通过用户请求调整。

## 10. 配置与密钥

- 仓库只提交 `.env.example`。
- 本地密码和密钥放在未跟踪的 `.env`。
- 生产环境通过部署平台或环境变量注入。
- Spring Boot 默认使用 `dev` profile；生产环境必须显式设置 `SPRING_PROFILES_ACTIVE=prod`。
- `application-prod.yml` 不提供数据库或 Redis 凭据默认值，生产启动时必须通过环境变量注入。
- 邮箱注册依赖 SMTP；第一版通过 `MAIL_HOST`、`MAIL_USERNAME`、`MAIL_PASSWORD` 等生产环境变量注入。后台动态配置进入第二阶段。
- 模型 API Key 使用 AES-GCM 加密，主密钥不进入数据库；SMTP 密码不写入数据库。

### Windows 复用虚拟机 Runner

Windows 不启动 Docker。虚拟机 Runner 保持只在 Compose 内网暴露，通过 SSH 隧道转发到本机：

```powershell
ssh -N -L 9130:<Runner容器IP>:9130 dshops@192.168.101.128
```

Runner 容器 IP 可在虚拟机执行 `docker inspect` 获取。将虚拟机 Runner Token 保存到被 Git 忽略的 `.secrets/runner-token` 后，启动本地后端：

```powershell
$env:RUNNER_TOKEN=(Get-Content -Raw '.secrets/runner-token').Trim()
cd server
mvn spring-boot:run
```

如本地后端使用非默认端口，启动前端时通过 `VITE_API_PROXY_TARGET` 指定，例如 `$env:VITE_API_PROXY_TARGET='http://localhost:9124'`。Token、虚拟机密码和本地私有配置均不得提交。

## 11. Git 工作流

- 主分支：`main`
- 功能分支：`feature/<name>`
- 修复分支：`fix/<name>`
- 每个提交保持可构建，提交信息描述一个完整变更。
- 禁止提交密钥、构建产物和本地配置。
- GitHub 远程仓库及飞书文档只在用户审核并明确要求后创建或同步。

## 12. 开发里程碑

1. 工程骨架、文档、Docker Compose、基础页面和健康检查。
2. 邮箱注册、Sa-Token 登录、管理员初始化和用户管理。
3. 模型配置中心与 Spring AI 流式聊天。
4. 会话历史、Markdown 和代码高亮。
5. 受限代码 Runner 与运行结果展示。
6. 安全检查、Linux 部署、端到端验收。

## 13. 注释与接口文档规范

- 对事务边界、异步/响应式生命周期、安全校验、上下文裁剪、协议转换等非显然逻辑说明“为什么这样做”。
- 公共 Service 方法和跨层协议需要简短 Javadoc；实体字段、简单 CRUD、显而易见的赋值不写重复注释。
- 临时限制必须说明当前上限和后续升级条件，不能只留下没有原因的魔法数字。
- 新增或修改 Controller 时同步维护 Swagger `summary`、必要的 `description`、请求字段说明和 `docs/api.md`。
- SSE、文件下载等非普通 JSON 接口必须给出完整事件或响应示例。

## 14. 质量门槛

- 后端：`mvn test`。
- 前端：`pnpm typecheck`、`pnpm test`、`pnpm build`。
- 安全边界和非平凡解析逻辑必须有自动化测试。
- 合并前检查 `git diff`，不得混入密钥和无关文件。

第一版的实际 Linux 部署与端到端结果见 [验收记录](acceptance.md)。
