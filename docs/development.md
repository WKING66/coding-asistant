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
├── runner/                 Java 代码运行器（独立 Spring Boot 服务）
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

当前实现中，Java 业务服务仅连接内网 Runner HTTP 接口；只有 Runner 容器挂载 Docker Socket。Runner 不映射宿主机端口，且要求独立 Token。

Runner 是独立的 Spring Boot 服务，与后端同一套 Spring Boot 版本，但刻意停在 Java 17，以便用本机默认 JDK 就能构建和跑测试。HTTP 层是 `@RestController`，配置是 `@ConfigurationProperties`（键名与历史版本一致，`RUNNER_*` 环境变量由 `LegacyEnvConfig` 映射），拉取由 `@Scheduled` 驱动；容器操作通过 docker-java 直接调用 Docker API，不依赖 docker CLI 和子进程，因此不拼命令行、不解析 CLI 输出、不自己管读取线程。对外契约（三个接口、状态码与响应体形状）与历史版本完全一致，服务端客户端不需要跟着改。

隔离规格（断网、只读根文件系统、丢弃 capabilities、禁止提权、非 root 用户）硬编码在 `ContainerSpec`，刻意不进入配置——它们被改错就等于沙箱失效，而调整它们没有业务理由。

源码通过容器的 `RUNNER_SOURCE` 环境变量传入，不进入命令行参数。需要落盘的语言（Java 的文件名必须匹配 public 类名）先写进 tmpfs 工作目录 `/w`；该 tmpfs 必须显式声明 `mode=1777`，否则守护进程按 755 创建，非 root 用户无法写入。

默认限制：单次 12 秒、0.5 CPU、256 MB 内存、64 PID、总输出 1 MB，最多同时运行 2 个容器。12 秒包含 Java 编译及 JVM 启动时间。

执行限制、镜像策略和语言表由服务端配置中心下发（见第 10 节），管理端「代码运行」页面随时可查可改，运行器按刷新周期自动拉取生效，不需要重启。`runner/runner.properties` 只在两种情况下生效：没有配置 `server.baseUrl`（独立运行），或者配置中心暂时不可达。启动时只检查镜像是否存在并告警，不会因为拉不到镜像而拒绝启动，缺失镜像可先 `docker pull` 或把镜像策略设为 `pull`。每次执行创建的容器都带 `coding-assistant.runner=1` 标签，异常残留可用 `docker container prune --filter label=coding-assistant.runner=1` 清理。

## 10. 配置与密钥

- 仓库只提交 `.env.example`。
- 本地密码和密钥放在未跟踪的 `.env`。
- 生产环境通过部署平台或环境变量注入。
- Spring Boot 默认使用 `dev` profile；生产环境必须显式设置 `SPRING_PROFILES_ACTIVE=prod`。
- `application-prod.yml` 不提供数据库或 Redis 凭据默认值，生产启动时必须通过环境变量注入。
- 邮箱注册依赖 SMTP；第一版通过 `MAIL_HOST`、`MAIL_USERNAME`、`MAIL_PASSWORD` 等生产环境变量注入。后台动态配置进入第二阶段。
- 模型 API Key 使用 AES-GCM 加密，主密钥不进入数据库；SMTP 密码不写入数据库。
- 代码运行配置存在 `system_config` 表的 `runner.execution` 键（单个 JSON），由管理端「代码运行」页面维护，运行器定时拉取。它不属于密钥，因此不加密；断网、只读文件系统等隔离项不在其中，固定在运行器代码里。

### 代码运行配置中心如何工作（推拉模型）

- 管理端页面 `/admin/runner-config` 读写 `system_config` 的 `runner.execution` 键，保存前做字段级校验（`4002` 返回具体原因）。
- **推送**：服务端启动完成后、以及每次保存配置后，主动 `POST {runner}/config`（请求头 `X-Runner-Token`）把配置送过去，立即生效；推送是尽力而为的，失败只记告警，不影响保存结果。
- **落盘**：运行器每次应用成功都把配置写进缓存文件（`cache.path`，容器里是 `/app/state/runner-config.json`，挂在持久卷上）。重启后先加载它，不必等 server 就绪，也不会退回本地文件里的旧限制。
- **拉取**：运行器收到运行请求时检查是否超过刷新周期（`config.refreshSeconds`，默认 300 秒 / 5 分钟），超过才 `GET {server}/api/internal/runner-config`。推送才是主要生效途径，拉取只是推送丢失时的兜底，所以间隔放得比较宽。
- **失败节奏**：拉取失败先按 `config.retrySeconds`（默认 10 秒）重试，最多 `config.maxRetries`（默认 3）次；重试用尽后进入静默期，每 `config.silentSeconds`（默认 60 秒）只尝试一次、不再重复告警，直到恢复（恢复时记一条 INFO）。全程继续沿用上一次收到的配置，从未成功过才用本地文件。
- **新旧判断**：配置里带服务端单调生成的 `revision`。推送和拉取都走同一套校验与修订号判断，比本地旧的版本一律忽略，避免乱序到达的旧配置把新配置改回去。
- 收到的内容是"不可信输入"：所有数值做范围校验、语言表逐条校验，任何一项非法就整包丢弃并继续用当前配置。
- 排查"改了没生效"时看运行器健康检查：`GET http://<runner>:9130/health` 返回 `configFrom`（`server` / `cache` / `local`）、`configRevision`、`configCacheEnabled`、`executionTimeoutSeconds`、`maxConcurrent`、`languages`。
- 运行器对外只有三个接口：`GET /health`、`POST /config`（接收推送）、`POST /run`（执行代码），后两个都要求 `X-Runner-Token`。

### Windows 本地调试代码运行

Windows 不启动 Docker，本地 Runner 直接借用虚拟机的 Docker 守护进程。以下流程同时验证了配置中心闭环。

1. 打开指向虚拟机 Docker 的 SSH 隧道。虚拟机（或中间网络设备）会掐掉长时间空闲的连接，直接跑一条 `ssh -N` 隧道往往在几十分钟后静默断开，
   之后所有代码运行都会报"代码运行服务不可用"，所以建议用带自动重连的循环：

```powershell
while ($true) {
  ssh -N -o ExitOnForwardFailure=yes -o ServerAliveInterval=15 -o ServerAliveCountMax=3 -o TCPKeepAlive=yes `
      -L 127.0.0.1:2375:/var/run/docker.sock dshops@192.168.101.128
  Write-Output "隧道断开，5 秒后重连"
  Start-Sleep -Seconds 5
}
```

   验证隧道是否可用：`curl.exe -s -o NUL -w "%{http_code}" http://127.0.0.1:2375/_ping` 应返回 200。

2. 另开一个窗口，本地启动代码运行器（走虚拟机 Docker，并指向本地后端）：

```powershell
$env:DOCKER_HOST='tcp://127.0.0.1:2375'
$env:RUNNER_PORT='9130'
$env:RUNNER_TOKEN=(Get-Content -Raw '.secrets/runner-token').Trim()
$env:RUNNER_SERVER_BASE_URL='http://localhost:9123'
cd runner
mvn -q package -DskipTests
java -jar target/runner.jar
```

3. 第三个窗口启动后端（需要 JDK 21，`JAVA_HOME` 指向 21 而不是默认的 17）：

```powershell
$env:RUNNER_TOKEN=(Get-Content -Raw '.secrets/runner-token').Trim()
$env:RUNNER_BASE_URL='http://localhost:9130'
cd server
mvn spring-boot:run
```

4. 第四个窗口启动前端：

```powershell
cd web
pnpm dev
```

5. 浏览器用管理员账号登录 → 右上角头像 → 管理后台 → 顶部「代码运行」标签页。页面会显示当前配置与来源（内置默认值／已保存的配置）。

6. 验证闭环：把「单次超时（秒）」改成 `3` 并保存，然后在聊天里运行一段会睡 5 秒的 Python 代码：

```python
import time
time.sleep(5)
print("done")
```

预期结果：运行结果为 `TIMED_OUT`（而不是等满 12 秒）。**保存后立即生效**：服务端保存成功就会把配置推给运行器；
即使这次推送丢了（比如运行器刚好在重启），也会在重试与静默节奏之后按拉取周期补上（默认最长 5 分钟）。
再把超时改回 `12` 并保存，重新运行应当成功输出 `done`。

7. 独立验证运行器侧是否已拿到配置：

```powershell
curl.exe -s http://127.0.0.1:9130/health
```

`configFrom` 应为 `server`，`configRevision` 与上次保存对应，`executionTimeoutSeconds` 与页面一致。
若显示 `local`，说明运行器连不上后端或 `RUNNER_SERVER_BASE_URL` 没生效，此时它仍会用本地文件里的配置继续服务。

8. 验证落盘缓存：停掉运行器再重新启动（后端保持运行），`/health` 的 `configFrom` 在重新拉到配置前应为 `cache`，
且 `configRevision` 与上一次相同 —— 说明重启没有退回 `runner.properties` 里的旧限制。

9. 验证失败兜底：停掉后端后再运行一次代码，仍能正常执行（用的是停止前最后一次收到的配置）。
   拉取失败会先重试 `config.maxRetries` 次（间隔 `config.retrySeconds`，默认 10 秒），之后进入静默期（每 `config.silentSeconds` 默认 60 秒尝试一次、不再重复告警），恢复时日志会有一条"已恢复与配置中心的连接"。
   想快速观察这个节奏，可以临时把这三个值调小后重启运行器。

> 提示：单元测试里 `runner/src/test/java/.../ConfigSourceTest.java` 用本地 HTTP 服务覆盖了拉取、刷新、非法内容拒绝和不可达回退，改这块逻辑时先跑 `mvn -f runner/pom.xml test`。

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
- 代码运行器：`mvn -f runner/pom.xml test`。
- 前端：`pnpm typecheck`、`pnpm test`、`pnpm build`。
- 安全边界和非平凡解析逻辑必须有自动化测试。
- 合并前检查 `git diff`，不得混入密钥和无关文件。

第一版的实际 Linux 部署与端到端结果见 [验收记录](acceptance.md)。
