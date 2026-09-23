# AI 编程助手 架构总览

## 0. 这份文档解决什么问题

本仓库是一个网页版的 AI 编程助手：用户在浏览器里向 AI 提问，AI 的回答里如果带代码，可以点一下按钮直接运行并看到输出结果。

本文用一张架构图加全是大白话的说明，让完全不写代码的人也能看懂系统里有哪些模块、谁和谁说话、数据往哪里流。

阅读顺序建议：先看第 1 节记住六个角色，再看第 2 节的架构图，然后按需要看后面某一节的细节。

## 1. 先记住六个角色

1. web/ 前端：餐厅的前台和菜单。用户看得见、点得到的一切都在这里，它自己不存数据，只负责展示和把请求转出去。
2. server/ 后端：后厨。真正干活的地方：核对身份、和大模型对话、记账、安排代码运行。
3. MySQL 数据库：后厨的账本。用户、会话、聊天记录、模型配置、运行记录都写在这里，服务重启也不会丢。
4. Redis 缓存：前台寄存柜。只放登录状态这类临时凭证，丢了顶多重新登录一次，不影响账本。
5. 大模型服务：外请的专家。也就是 OpenAI 兼容服务或本地 Ollama，负责生成回答内容。
6. Runner 代码运行器：一间带玻璃墙的隔离实验室。只负责运行代码，断网、限时、限量，跑完就把容器毁掉。

## 2. 架构总览图

```mermaid
flowchart TB
    U["用户 · 用浏览器访问"]

    subgraph FE["① 前端 web/ —— 用户看到的界面"]
        F1["登录 / 注册 / 改密码页"]
        F2["聊天页：提问、看回答、复制代码"]
        F3["回答里代码块的「运行」按钮"]
        F4["管理后台：用户管理、模型配置"]
    end

    subgraph BE["② 后端 server/ —— 真正干活的大脑"]
        C1["Controller 接口层：接收请求、校验参数"]
        C2["Service 业务层：认证、对话、运行、管理规则"]
        C3["Mapper 数据访问层：读写数据库"]
        C4["Config 配置层：安全拦截、模型客户端、运行器客户端"]
    end

    subgraph DATA["③ 数据"]
        DB[("MySQL：用户、会话、消息、模型配置、运行记录")]
        RD[("Redis：登录状态")]
    end

    subgraph LLM["④ 外部大模型"]
        L1["OpenAI 兼容服务"]
        L2["本地 Ollama"]
    end

    subgraph BOX["⑤ 内网隔离区 —— 全系统唯一运行用户代码的地方"]
        R1["Runner 服务：校验专用令牌后接活"]
        R2["一次性 Docker 容器：断网、限 CPU / 内存 / 时间"]
    end

    U --> FE
    FE -- "HTTP /api 请求，带 Bearer 令牌" --> C1
    C1 --> C2
    C2 --> C3
    C3 --> DB
    C2 -- "读写登录状态" --> RD
    C2 -- "流式对话 SSE" --> L1
    C2 --> L2
    C2 -- "只传语言和源码，绝不传镜像或命令" --> R1
    R1 --> R2
    R2 -- "标准输出 / 错误 / 退出码" --> R1
    R1 -- "运行结果" --> C2
    C2 -. "增量文字沿原路推回页面" .-> F2
```

读图提示：

- 实线箭头是请求往哪走，虚线是结果沿原路回来。
- ⑤ 号区域是全系统唯一会执行用户代码的地方，它与其它部分完全隔离：断网、非 root、只读文件系统、每次新建容器。
- 前端永远不会直接连数据库、大模型或运行器，所有请求都必须经过后端。

## 3. 一次对话是怎么完成的

```mermaid
sequenceDiagram
    autonumber
    participant U as 用户（浏览器）
    participant F as 前端聊天页
    participant B as 后端对话服务
    participant D as MySQL
    participant A as 大模型服务

    U->>F: 输入问题，点发送
    F->>B: POST /api/conversations/stream
    B->>D: 保存用户这条提问
    B->>D: 取出该会话的历史消息，裁剪成上下文
    B->>A: 转发上下文，要求流式回答
    loop 模型每生成一小段文字
        A-->>B: 增量文字
        B-->>F: SSE 事件 delta
        F-->>U: 屏幕上逐字显示
    end
    B->>D: 保存完整回答
    B-->>F: SSE 事件 done
    F-->>U: 允许复制代码、点击运行
```

要点：

- 前端用 POST 加 fetch 读取流式响应，因为浏览器的 EventSource 不能带 Bearer 令牌。
- 历史消息的事实来源永远是 MySQL，Redis 只保存登录状态。
- 用户点停止生成时，前端用 AbortController 断开，后端把取消信号继续传给上游模型。
- 模型配置每次请求都从数据库重新读取并创建客户端，改了密钥或参数立即生效。

## 4. 一次「运行代码」是怎么完成的

```mermaid
sequenceDiagram
    autonumber
    participant U as 用户
    participant F as 前端
    participant B as 后端运行服务
    participant R as Runner
    participant X as 一次性容器

    U->>F: 点回答里代码块的「运行」
    F->>B: POST /api/code-executions，只传 messageId 和 codeBlockIndex
    Note over B: 服务端自己从已完成的助手消息里重新提取代码，请求里不接受源码、镜像或命令
    B->>B: 写入一条运行中记录
    B->>R: 发送语言 + 源码，带专用令牌 X-Runner-Token
    R->>X: docker run 一次性容器，断网、限资源
    X-->>R: 标准输出、错误、退出码、耗时
    R-->>B: 运行结果
    B->>B: 回填运行记录状态（成功 / 失败 / 超时）
    B-->>F: 结果
    F-->>U: 页面展示输出
```

运行隔离的硬性限制（都由 Runner 固定，用户无法通过请求修改）：

- 网络为 none，容器内不能访问任何网络。
- 非 root 用户运行，根文件系统只读，临时目录用 tmpfs。
- 限制 0.5 CPU、256 MB 内存、64 个进程、单次 12 秒、总输出 1 MB，最多同时跑 2 个。
- 丢弃全部 Linux capabilities，禁止提权。
- 只有 Runner 容器挂载宿主机 Docker Socket，业务服务不接触它，Runner 也不对外映射端口。

## 5. 仓库目录与模块对照

```text
coding-asistant/
├── web/                 Vue 3 前端（界面）
├── server/              Spring Boot 后端（业务）
├── runner/              Java 写的代码运行器（隔离实验室）
├── deploy/mysql/        建库建表和初始化脚本
├── docs/                需求、开发、接口、部署、排期、验收和本文档
├── docker-compose.yml   一键串起 mysql / redis / runner / server / web
├── .github/workflows/   CI 流水线
└── .env.example         部署所需环境变量的模板
```

- web/ 负责界面，用 Vue 3、Vue Router、Pinia、Element Plus 和 Tailwind。禁止在页面里直接写 fetch，所有请求走 src/api。
- server/ 是单体三层架构，按 controller、service、mapper、entity、config、common、util 分包，不拆微服务。
- runner/ 是一个独立的 Spring Boot 小服务（Java 17，与后端同一套 Spring Boot；通过 docker-java 调用 Docker API），只暴露健康检查、接收配置推送和执行代码三个接口，语言支持 Java、Python、JavaScript；执行限制与语言表由服务端配置中心下发（管理端「代码运行」页面可查可改，保存后立即推送、运行器另外定时拉取兜底并落盘缓存），本地 runner.properties 只作兜底。
- deploy/mysql/ 只在空库时自动执行建表脚本，日常变更脚本需人工按顺序执行。
- docs/ 存放全部项目文档，知识库里的文档都由这些文件同步生成。

## 6. 后端内部的分层

```text
com.codingassistant
├── controller   对外接口：只做协议解析和参数校验
├── service      业务接口
│   └── impl     业务实现：认证、对话、运行、模型配置、用户管理
├── mapper       MyBatis-Plus 数据访问
├── entity       与数据库表一一对应的对象
├── config       Sa-Token 安全、模型客户端工厂、Runner 客户端、OpenAPI
├── common       统一响应体、业务错误码、全局异常处理
└── util         密码哈希、密钥加解密、Markdown 代码块解析
```

一句话规则：controller 不写业务，service 不直接拼 SQL，mapper 不做判断，安全校验在后端而不在前端。

## 7. 数据库里都有什么

- app_user：用户账号，含角色、状态和首次登录必须改密标记，密码只存 BCrypt 哈希。
- conversation：一个会话，属于某个用户。
- chat_message：会话里的每条消息，含角色、状态和内容。
- model_provider：模型服务商，含类型、地址和加密后的 API Key。
- model_config：某服务商下的可用模型，含温度、超时、最大输出等参数。
- code_execution：每次代码运行的语言、状态、输出、退出码和耗时。
- system_config：系统级配置项，当前存放代码运行配置（管理端「代码运行」页面维护，运行器定时拉取）。

所有密钥字段只存密文，加密密钥来自环境变量 CONFIG_ENCRYPTION_KEY。

## 8. 生产部署形态

```mermaid
flowchart LR
    B["用户浏览器"] -- "HTTP 80" --> W["web 容器：Nginx 静态页 + /api 反向代理"]
    W -- "代理到 server:8080" --> S["server 容器：Spring Boot 应用"]
    S -- "仅容器内网" --> M[("mysql 容器 3306")]
    S -- "仅容器内网" --> R[("redis 容器 6379")]
    S -- "内网 HTTP 加专用令牌" --> X["runner 容器 9130，不映射宿主机端口"]
    X -- "挂载 docker.sock" --> H["宿主机 Docker"]
    H -- "启动" --> Y["一次性执行容器，断网"]
    S -. "HTTPS 出网" .-> Z["外部大模型 API"]
```

- 只有 web 容器对外暴露端口，其余服务都在容器内网，靠服务名互相访问。
- 启动顺序由健康检查保证：先 mysql 和 redis，再 runner，再 server，最后 web。
- 生产环境必须设置 SPRING_PROFILES_ACTIVE=prod，缺少必需环境变量时应用会拒绝启动。

## 9. 三条安全底线

1. 用户代码只在内网 Runner 的一次性容器里运行，断网、限资源、跑完即毁。
2. 请求里不带源码：运行接口只接受消息编号和代码块序号，服务端自己重新提取代码，用户无法指定镜像或命令。
3. 权限判断在后端：前端路由守卫只改善体验，真正的登录与管理员校验由后端 Sa-Token 完成，数据库密钥只存密文。

## 10. 想改功能时该动哪里

- 改界面样式或交互：web/src/views 和 web/src/styles。
- 加一个接口：先在 server 的 controller 加方法，再在 service 与 impl 写业务，最后在 web/src/api 加调用。
- 换大模型或调模型参数：管理后台的模型配置页，对应 model_provider 与 model_config 两张表。
- 改运行环境、资源上限或语言支持：管理后台「代码运行」页面（存 system_config，运行器自动拉取）；执行逻辑在 runner/src/main/java，改完要同步更新开发文档里的安全限制说明。
- 改数据库结构：deploy/mysql/init.sql 用于新环境，已有环境的变更脚本放在 deploy/mysql/upgrade 并人工执行。
