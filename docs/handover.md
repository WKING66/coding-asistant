# 变更与交接说明

本文说明接手项目后做了哪些改动、新增了哪些能力、以及后续对接应当先读哪些内容。
面向接手开发、运维或评审的人，读完这一篇可以知道"改了什么、为什么这么改、去哪里看细节"。

## 1. 交接基线

- 接手时仓库状态：`main` @ `7ba3aa8`（第一版验收完成）。
- 那时的代码运行模块：单文件 Python 脚本 `runner/runner.py`，通过 `subprocess` 拼 `docker run` 命令执行用户代码；执行限制、镜像和语言表全部写死在脚本里，改任何一项都要改代码并重新构建镜像。
- 本次交接范围：代码运行模块重写为 Java、新增运行期配置中心（管理端可查可改）、接口错误语义修复、文档与 CI 同步。
- 另外：工作区里原本存在一套未提交的前端改动（登录过期提示），本次一并提交，见第 3.6 节。

## 2. 改动总览

| 模块 | 改动 | 原因 |
| --- | --- | --- |
| `runner/` | Python 单文件 → Java 服务（纯 JDK + docker-java，不使用 Spring） | 去掉命令行拼接、子进程管理和 CLI 输出解析；依赖面更小；与后端同语言便于维护 |
| `server/` | 新增代码运行配置中心（读写 + 校验 + 推送 + 内部拉取接口） | 执行限制和语言表要能在管理端改、改完立即生效，而不是改文件重启 |
| `server/` | 修复请求体解析失败、路径不存在返回 500 的问题 | 调用方会把 500 误判成服务端故障，且日志会打出整段堆栈 |
| `web/` | 新增管理后台「代码运行」页面与 API 模块 | 让上面的配置中心有界面可用 |
| `docker-compose.yml` / `.github/workflows/ci.yml` | 适配 Java 运行器、配置文件挂载、持久卷、CI 改用 Maven 跑运行器测试 | 部署与流水线要跟上 |
| `docs/` | 新增架构总览与本文；更新开发、API、验收文档 | 约束、接口和排查方式都要有文档可查 |

## 3. 新增功能

### 3.1 代码运行配置中心（本次最大的新增能力）

- 位置：管理后台「代码运行」标签页（`/admin/runner-config`），仅管理员可见。
- 可配置内容：单次超时、输出上限、并发上限、CPU、内存、进程数、临时目录容量、容器运行时（填 `runsc` 即切到 gVisor）、镜像策略、以及**语言表**（每种语言的镜像、源码文件名、命令模板、别名）。
- 存储：`system_config` 表的 `runner.execution` 键，值是一份 JSON。新增配置项不需要改表结构。
- 生效路径（推拉结合）：

```text
管理端保存 ──▶ 写库 ──▶ 立即 POST {runner}/config ──▶ 运行器生效 + 落盘缓存
服务端启动完成 ──▶ 同样推一次（补上 compose 启动顺序造成的空窗）
运行器 ──▶ 定时 GET /api/internal/runner-config（默认 5 分钟）作为兜底
```

- 失败节奏：拉取失败先按 10 秒重试 3 次；仍失败则进入静默期，每 60 秒尝试一次且不再重复告警，恢复时记一条 INFO。
- 新旧判断：配置里带服务端单调递增的 `revision`，比本地旧的推送或拉取一律忽略，避免乱序把新配置改回旧值。
- 重启行为：运行器把收到的配置写进 `cache.path`（容器里挂在 `runner-state` 卷上），重启后先加载它，不会退回本地文件里的旧限制。
- 排查入口：`GET http://<runner>:9130/health` 返回 `configFrom`（`server` / `cache` / `local`）、`configRevision`、当前超时与并发。

### 3.2 语言表可配置：新增语言不用改代码

在管理端加一组 `language.<id>.*`（或直接编辑 `runner/runner.properties`）即可新增语言；命令模板支持 `{source}`、`{file}`、`{workDir}`、`{className}`、`{mainClass}` 占位符，源码通过环境变量 `RUNNER_SOURCE` 传入容器。当前内置 Python、JavaScript、Java 三种。

### 3.3 运行器重写为 Java

- 通过 docker-java 直接调用 Docker API：不拼命令行、不管子进程、不解析 CLI 输出。
- 仍然自己负责三件必须有人负责的事：并发上限、超时强杀、输出上限。
- 隔离规格（断网、只读根文件系统、丢弃全部 capabilities、禁止提权、非 root）**硬编码**在 `ContainerSpec`，不接受配置。
- 每次执行创建的容器带 `coding-assistant.runner=1` 标签，异常残留可用 `docker container prune --filter label=coding-assistant.runner=1` 清理。

### 3.4 接口错误语义修复

- 请求体解析失败（JSON 语法错误、字段类型不符、给基本类型传 `null`）→ `400 / 1001 请求体格式不正确`（原来 500）。
- 路径不存在 → `404 / 1405 接口不存在`（原来 500 + 整段堆栈）。
- 配置保存校验失败 → `400 / 4002` + 指明字段（原来可能被 Bean Validation 先拦成 `1001` 且不带字段名）。

### 3.5 前端（本次新增）

- 管理后台「代码运行」页面：执行限制表单 + 语言表增删改，显示"当前配置来源是内置默认值还是已保存的配置"与更新时间。
- 顶部导航新增第三个标签，与「用户管理」「模型配置」并列。

### 3.6 前端（仓库里原有、本次一并提交）

登录过期提示：共享的存储键常量、401 时标记会话过期并清理 Token、登录页提示"登录已过期，请重新登录"、以及 Element Plus 消息组件样式导入。这部分是接手前就在工作区里的改动，不是本次新增。

## 4. 关键设计决策（以及为什么）

| 决策 | 原因 |
| --- | --- |
| 隔离不变量硬编码，不进配置 | 断网/只读根/cap-drop/非 root/禁止提权被改错就等于沙箱失效，而调整它们没有任何业务理由 |
| 源码用环境变量 `RUNNER_SOURCE` 送进容器 | 只读根文件系统下 `docker cp` 会被守护进程直接拒绝（即使容器已在运行）；attach 走连接劫持，部分传输层实现不完整 |
| 工作目录 tmpfs 必须显式 `mode=1777` | 镜像里不存在的工作目录会被守护进程建成 755，非 root 用户随后无法写入（Java 编译产物需要写盘） |
| **运行器采用 Spring Boot**（最初刻意不用框架，按维护与扩展需要改回） | 与服务端同一套生命周期、配置绑定和测试方式，后续加接口或加配置项成本明显更低。代价是依赖面变大，而这个进程持有 Docker Socket，因此：仍然只带 JRE、不引入 WebFlux、显式声明 Jackson 并自己定义 ObjectMapper bean（`spring-boot-starter-webmvc` 不再传递 JSON 自动配置） |
| 运行器停在 Java 17，后端用 21 | 让运行器能用本机默认 JDK 直接构建和跑测试；两者职责不同，没必要同步版本 |
| 接口契约、配置键、环境变量名一律保持兼容 | 升级实现不应该牵动服务端客户端、docker-compose、部署文档；`RUNNER_*` 由 `LegacyEnvConfig` 映射到 Spring 属性 |
| 校验只留服务端一处（去掉 Bean Validation 注解） | 两套校验会返回不一致的错误码和消息，前端无法统一处理 |
| 推送尽力而为，DB 才是事实来源 | 保存不能因为运行器重启而失败；漏推的由拉取兜底，最多晚一个刷新周期 |
| 运行器拉到的内容全部重新校验 | 跨进程边界视为不可信输入，任何一项非法就整包丢弃并沿用当前配置 |

## 5. 文件地图（新增与改动）

**运行器（`runner/`）**

| 文件 | 作用 |
| --- | --- |
| `src/main/java/.../RunnerApplication.java` | Spring Boot 入口；定义 ObjectMapper 与 DockerClient 两个 bean |
| `src/main/java/.../RunnerSettings.java` | `@ConfigurationProperties` 配置绑定与启动期校验（键名与历史一致） |
| `src/main/java/.../LegacyEnvConfig.java` | 把 `RUNNER_*` 环境变量映射成 Spring 属性名，部署侧零改动 |
| `src/main/java/.../TokenAuthFilter.java` | `/run`、`/config` 的共享令牌校验 + 请求体过大拦截 |
| `src/main/java/.../RunnerController.java` | `GET /health`、`POST /config`、`POST /run`，状态码与响应体保持历史形状 |
| `src/main/java/.../ConfigSource.java` | 推拉模型：接收推送、落盘缓存、定时拉取、修订号守卫、字段校验 |
| `src/main/java/.../ContainerSpec.java` | 一次性容器的固定安全规格（隔离不变量都在这） |
| `src/main/java/.../DockerExecutor.java` | 建容器 → 启动 → 限时等待 → 收输出 → 删容器 |
| `src/main/java/.../StartupTasks.java` | 启动日志与按本地配置检查镜像（不阻断启动） |
| `src/main/resources/application.yml` | 应用名与 `runner.properties` 的加载位置 |
| `runner.properties` | 可编辑配置文件：限制、镜像策略、语言表、配置中心地址与节奏 |
| `Dockerfile` / `.dockerignore` | 多阶段构建：Maven 构建可执行 jar，运行阶段只带 JRE、不需要 docker CLI |

**服务端（`server/`）**

| 文件 | 作用 |
| --- | --- |
| `service/RunnerConfigService.java` + `impl/RunnerConfigServiceImpl.java` | 配置契约、校验、读写 `system_config`、revision 生成 |
| `controller/RunnerConfigController.java` | 管理端 `GET/PUT /api/admin/runner-config` + 内部 `GET /api/internal/runner-config` |
| `config/RunnerConfigPusher.java` | 启动后与每次保存后推送配置给运行器（尽力而为） |
| `entity/SystemConfig.java` + `mapper/SystemConfigMapper.java` | `system_config` 表映射 |
| `common/GlobalExceptionHandler.java` | 新增请求体解析失败 → 400、路径不存在 → 404 |
| `config/SaTokenConfig.java` | 放行 `/api/internal/**`（改用共享令牌校验） |

**前端（`web/`）**

| 文件 | 作用 |
| --- | --- |
| `views/AdminRunnerConfigView.vue` | 管理后台「代码运行」页面 |
| `api/runnerConfig.ts` | 配置中心 API 封装 |
| `router/index.ts` | 新增 `/admin/runner-config` 路由 |
| `views/AdminUsersView.vue`、`AdminProvidersView.vue` | 顶部导航新增「代码运行」标签 |

## 6. 后续对接先看这些

| 顺序 | 文档 | 什么时候看 |
| --- | --- | --- |
| 1 | `README.md` | 第一次拿到项目：技术栈、目录、本地开发步骤 |
| 2 | 本文 | 交接：改了什么、新增什么、遗留什么 |
| 3 | `docs/architecture.md` | 想快速理解整体结构：数据流、模块关系、部署形态 |
| 4 | `docs/development.md` | 改代码前必看：仓库结构、后端分层、认证授权、代码执行安全约束、配置中心如何工作、Windows 本地调试流程 |
| 5 | `docs/api.md` | 对接接口：请求/响应、SSE 事件、业务错误码、配置中心契约 |
| 6 | `docs/deployment.md` | 上生产：环境变量、健康检查、HTTPS、运维命令 |
| 7 | `runner/runner.properties` | 调运行器行为：每个配置项的注释就是说明 |
| 8 | `docs/acceptance.md`、`docs/roadmap.md`、`docs/phase-2-plan.md` | 了解已完成范围、历史验收结论与后续规划 |
| 9 | `.github/workflows/ci.yml` | 质量门槛：后端/运行器 Maven 测试、前端测试与构建、compose 校验 |

代码入口建议按这个顺序读：`RunnerApplication` → `ConfigSource`（配置怎么来）→ `ContainerSpec`（沙箱长什么样）→ `DockerExecutor`（怎么跑）；服务端 `RunnerConfigController` → `RunnerConfigServiceImpl` → `RunnerConfigPusher`；前端 `AdminRunnerConfigView.vue`。

## 7. 本地与服务器怎么跑

**本地（Windows）**

1. 打开 Docker 隧道（代码容器实际跑在虚拟机上）：隧道会被虚拟机或中间设备掐断，用带自动重连的循环而不是单条 `ssh -N`，
   具体命令与验证方式见 `docs/development.md` 第 10 节；隧道断了的表现是"代码运行服务不可用"。
2. 起运行器：设 `DOCKER_HOST=tcp://127.0.0.1:2375`、`RUNNER_TOKEN`、`RUNNER_SERVER_BASE_URL=http://localhost:9123`、`RUNNER_CONFIG_CACHE=<本地路径>`，然后 `java -jar runner/target/runner.jar`
3. 起后端：**服务端要求 JDK 21**，命令行 `mvn` 默认用的是 17，必须先 `$env:JAVA_HOME='<jdk21 路径>'`；`cd server && mvn spring-boot:run`（dev profile 默认连本机 MySQL 13306、Redis 6379）
4. 起前端：`cd web && pnpm dev`，浏览器用 `localhost` 访问（dev server 只绑 IPv6，用 `127.0.0.1` 会连不上）

完整步骤与验证预期见 `docs/development.md` 第 10 节。

**服务器**

```bash
docker compose --env-file .env up -d --build
```

运行器需要挂载 `/var/run/docker.sock`，只在内网暴露、不映射宿主机端口；`runner-state` 卷存放配置缓存。

**飞书知识库同步**

`.secrets/feishu_sync.py` 把仓库里的 Markdown 覆盖同步到飞书知识库（已存在的文档整篇重写，不会产生重复段落），
覆盖 `README.md` 与 `docs/` 下的文档。首次运行需要完成一次设备授权（会打印授权链接与授权码，约 4 分钟内有效），
之后令牌缓存到 `.secrets/feishu-token.json`（约 2 小时有效），重复运行不必再授权。

如果本机到 `accounts.feishu.cn` 的 TLS 握手不稳定（表现为 `URLError: [Errno 2]`、握手超时，连 `curl` 也失败），
就把 `README.md`、`docs/*.md`、`.env.feishu`、`.secrets/feishu_sync.py` 放到任一台网络正常的机器（例如部署用虚拟机）
的同一目录下，执行 `python3 .secrets/feishu_sync.py` 即可；脚本会自行完成授权与全量覆盖。

## 8. 已知遗留与技术债

| # | 问题 | 影响 | 建议 |
| --- | --- | --- | --- |
| 1 | 服务端把运行器的 429 折叠成 `502 / 4502「代码运行服务不可用」` | 并发满时用户看到"服务坏了"而不是"稍后再试" | 改 `CodeRunnerClient`：429 映射为独立错误码 + 提示文案（约 5 行） |
| 2 | 运行器仍然挂载 `docker.sock` | 运行器进程被攻破 ≈ 宿主机 root | 上 rootless Podman，或给执行容器加 `--runtime=runsc`（配置里填 `limit.runtime=runsc` 即可） |
| 3 | 服务端请求运行器的超时 15 秒，运行器执行上限 12 秒 | 极端情况下服务端先超时、记录状态与实际不符 | 把服务端超时提到 20 秒 |
| 4 | 后端没有加载 Spring 上下文的测试 | 例如缺 `ObjectMapper` bean 这类装配问题只能等启动才发现 | 后端补一个 `@SpringBootTest` 冒烟测试（需要 MySQL 或 H2）；运行器已经有 `RunnerHttpContractTest` 覆盖上下文装配与接口契约 |
| 5 | 运行器采用 Spring Boot 后依赖面变大 | 该进程持有 Docker Socket，理论上攻击面比原单文件实现大 | 已在镜像与依赖上收紧（只带 JRE、无 WebFlux、显式 Jackson）；安全要求再提高时可回到无框架实现，或给执行容器加 `runsc` |
| 6 | 默认值与 DB 默认值两处维护 | `runner/runner.properties` 和服务端 `RunnerConfigServiceImpl.defaults()` 需保持一致 | 加一条测试比对，或让服务端从运行器读取默认值 |
| 7 | 没有 `favicon.ico` | 浏览器控制台留一条 404 | 放一个图标即可 |
| 8 | 语言表「源码文件名」输入框的占位示例固定是 `{className}.java` | 对 Python/JavaScript 有误导 | 改成通用文案 |
| 9 | 飞书文档需要人工触发同步脚本并完成一次设备授权 | 文档可能落后于仓库；另外脚本用的是用户 OAuth 令牌（约 2 小时有效）且没有持久化 refresh_token，令牌过期后必须重新授权，无人值守会失败 | 重要变更后跑一次 `.secrets/feishu_sync.py`（本机连不上授权域名时按第 7 节在虚拟机上执行）。同步前先做只读校验更稳妥：应用凭证用 `POST /auth/v3/tenant_access_token/internal` 验 app_id/secret，再列知识库与节点验权限，确认有效再写入。要免人工，需改造脚本持久化 refresh_token 续期或把同步接进 CI |
| 10 | 本地测试脚本（API 矩阵、UI 流程）未入库 | 含本地路径与测试账号，不适合提交 | 需要时参照本文第 9 节复跑 |

## 9. 验证记录与复跑方式

本次交接前跑过的验证（可在本机复现）：

| 套件 | 命令 | 结果 |
| --- | --- | --- |
| 运行器单测 | `mvn -f runner/pom.xml test` | 覆盖配置绑定、隔离不变量、推拉与缓存、以及 Spring 上下文下的接口契约 |
| 服务端单测 | `mvn -f server/pom.xml test`（需 JDK 21） | 33 项通过 |
| 前端类型/测试/构建 | `pnpm typecheck && pnpm test && pnpm build`（`web/`） | 通过 |
| API 全链路 | 自建脚本：登录、权限、配置读写校验、三语言执行、异常映射、运行器契约、并发 429 | 34 项通过 |
| 浏览器 UI | 无头 Chrome 走登录 → 聊天 → 运行代码 → 管理端改配置 → 超时结果 → 移动端布局 | 10 项通过，控制台零错误 |
| AI 全链路 | 真实模型 SSE 流式 → 落库 → 执行生成代码 | 7 项通过 |

手工冒烟（推荐每次改完跑一遍）：

1. 管理端「代码运行」把单次超时改成 3 秒保存；
2. 在聊天里运行一段 `time.sleep(5)` 的代码 → 结果应为 `TIMED_OUT`（约 3 秒）；
3. `curl http://localhost:9130/health` → `configFrom` 为 `server`，`executionTimeoutSeconds` 与页面一致；
4. 改回 12 秒再运行 → `SUCCEEDED`。

## 10. 本次变更清单

提交（按顺序）：

- `refactor(runner): rewrite the code runner in Java with docker-java`
- `feat(server): manage code runner config from the admin console`
- `feat(web): add the code runner config page and session-expiry notice`
- `chore: sync docs, compose and CI with the Java runner`

主要文件：`runner/`（8 个 Java 源文件 + 4 个测试类 + `pom.xml` + `runner.properties` + `Dockerfile`，删除 `runner.py`/`test_runner.py`）、`server/`（配置中心 6 个新文件 + 异常处理与 Sa-Token 调整 + 12 项新测试）、`web/`（配置页与 API）、`docker-compose.yml`、`.github/workflows/ci.yml`、`.env.example`、`.gitignore`、`docs/architecture.md`（新增）、`docs/development.md`、`docs/api.md`、`docs/acceptance.md`。
