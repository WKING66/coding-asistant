# API 接口文档

> 本文说明接口用途、鉴权和流式协议；字段约束及在线调试以 Swagger 实时定义为准。

## 1. 访问地址

- API 根路径：`http://localhost:9123/api`
- Swagger UI：`http://localhost:9123/swagger-ui.html`
- OpenAPI JSON：`http://localhost:9123/v3/api-docs`
- OpenAPI YAML：`http://localhost:9123/v3/api-docs.yaml`

生产环境默认关闭 Swagger，可通过 `SWAGGER_ENABLED=true` 显式开启。

## 2. 通用约定

除 SSE 接口外，响应统一使用以下结构：

```json
{
  "code": 0,
  "message": "ok",
  "data": {}
}
```

- `code = 0` 表示成功。
- 失败时同时返回对应 HTTP 状态码和业务错误码。
- 受保护接口使用请求头：`Authorization: Bearer <token>`。
- `/api/admin/**` 除登录外还要求当前用户角色为 `ADMIN`。
- 时间字段使用 ISO-8601 格式。

## 3. 系统接口

### `GET /api/system/health`

公开健康检查，无需登录。

## 4. 认证接口

### `POST /api/auth/email-code`

向未注册邮箱发送六位注册验证码。

```json
{ "email": "user@example.com" }
```

同一邮箱 60 秒内不可重复发送，验证码有效期为 5 分钟。

### `POST /api/auth/register`

使用邮箱验证码注册普通用户，注册成功后直接返回登录 Token。

```json
{
  "email": "user@example.com",
  "password": "your-password",
  "code": "123456"
}
```

### `POST /api/auth/login`

仅使用邮箱和密码登录，不需要验证码。

```json
{
  "email": "user@example.com",
  "password": "your-password"
}
```

成功响应的 `data`：

```json
{
  "token": "token-value",
  "user": {
    "id": 1,
    "email": "user@example.com",
    "role": "USER",
    "mustChangePassword": false
  }
}
```

### `GET /api/auth/me`

查询当前登录用户。

### `POST /api/auth/password`

修改当前用户密码。

```json
{
  "currentPassword": "old-password",
  "newPassword": "new-password"
}
```

### `POST /api/auth/logout`

退出当前会话并使 Token 失效。

## 5. 普通用户模型接口

### `GET /api/models`

返回已启用服务商下的已启用模型。普通用户只能选择此接口返回的模型 ID。

```json
[
  {
    "id": 1,
    "displayName": "GPT",
    "providerName": "OpenAI",
    "isDefault": true
  }
]
```

## 6. 会话与流式聊天

### `GET /api/conversations`

按更新时间倒序查询当前用户自己的会话。

### `GET /api/conversations/{id}`

查询当前用户指定会话及其全部持久化消息。访问其他用户的会话统一返回会话不存在。

### `PATCH /api/conversations/{id}`

重命名当前用户自己的会话，标题不能为空且最长 255 字符。

```json
{ "title": "Java 并发编程" }
```

### `DELETE /api/conversations/{id}`

删除当前用户自己的会话及其全部消息。该操作不可恢复。

### `POST /api/conversations/stream`

发送用户消息并以 SSE 流式生成助手回复。

请求头：

```text
Accept: text/event-stream
Content-Type: application/json
Authorization: Bearer <token>
```

新建会话时不传 `conversationId`：

```json
{
  "modelId": 1,
  "content": "请用 Java 实现快速排序"
}
```

继续已有会话：

```json
{
  "conversationId": 12,
  "modelId": 1,
  "content": "补充单元测试"
}
```

事件顺序：

| 事件 | 含义 | 主要字段 |
| --- | --- | --- |
| `meta` | 会话和消息已持久化 | `conversationId`、`userMessageId`、`assistantMessageId`、`model` |
| `delta` | 本次新增的模型文本片段 | `content` |
| `done` | 生成完成且助手消息已落库 | `messageId` |
| `error` | 生成失败且失败状态已落库 | `messageId`、`message` |

示例：

```text
event: meta
data: {"conversationId":12,"userMessageId":31,"assistantMessageId":32,"model":"GPT"}

event: delta
data: {"content":"下面是实现："}

event: delta
data: {"content":"\n```java\n..."}

event: done
data: {"messageId":32}
```

客户端停止生成时应取消当前 HTTP 请求。服务端会保存已收到的内容，并把助手消息状态记录为 `CANCELLED`。当前每次请求最多携带最近 20 条已完成消息作为上下文。

### `POST /api/conversations/{id}/regenerate`

重新生成最后一条助手回复，无请求体。服务端使用会话当前模型和原上下文，并覆盖原助手消息，不会重复写入用户问题。SSE 事件格式与 `/stream` 一致。

## 7. 代码运行

### `POST /api/code-executions`

在受限容器中运行 AI 原始回复里的 Java、Python 或 JavaScript 代码块。请求只允许携带消息 ID 和代码块序号：

```json
{
  "messageId": 32,
  "codeBlockIndex": 0
}
```

接口不接收源码、命令、镜像或语言参数。服务端会重新从 MySQL 中的已完成助手消息提取对应代码，并校验会话归属。

```json
{
  "id": 8,
  "messageId": 32,
  "codeBlockIndex": 0,
  "language": "python",
  "status": "SUCCEEDED",
  "stdout": "hello\n",
  "stderr": "",
  "exitCode": 0,
  "durationMs": 185,
  "timedOut": false
}
```

Runner 使用一次性容器，禁用网络，并限制 CPU、内存、PID、运行时间和输出量。

### `GET /api/code-executions?conversationId={id}`

查询当前用户指定会话的全部运行记录。

### `GET /api/code-executions/{id}`

查询当前用户自己的单条运行记录。

## 8. 管理员用户接口

### `GET /api/admin/users`

分页查询用户。

| 参数 | 默认值 | 说明 |
| --- | --- | --- |
| `page` | `1` | 页码，从 1 开始 |
| `pageSize` | `20` | 每页数量，最大 100 |
| `keyword` | 空 | 按邮箱模糊搜索 |

### `POST /api/admin/users/admins`

创建管理员。新管理员首次登录后必须修改密码。

```json
{
  "email": "admin@example.com",
  "password": "initial-password"
}
```

### `PATCH /api/admin/users/{id}/status`

启用或禁用普通用户；不能通过此接口修改管理员状态。

```json
{ "status": "DISABLED" }
```

允许值：`ACTIVE`、`DISABLED`。

## 9. 管理员模型接口

### `GET /api/admin/model-providers`

查询全部服务商及其模型。API Key 只返回是否已配置，不返回明文或密文。

### `POST /api/admin/model-providers`

创建服务商。

### `PUT /api/admin/model-providers/{id}`

更新服务商。编辑时 `apiKey` 留空表示保留原密钥。

```json
{
  "name": "OpenAI",
  "providerType": "OPENAI_COMPATIBLE",
  "baseUrl": "https://api.openai.com/v1",
  "apiKey": "secret-key",
  "enabled": true
}
```

`providerType` 允许值：`OPENAI_COMPATIBLE`、`OLLAMA`。Ollama 可不配置 API Key，但 Base URL 应指向兼容 OpenAI 的 `/v1` 接口。

### `POST /api/admin/model-providers/{providerId}/models`

创建模型。

### `PUT /api/admin/model-providers/{providerId}/models/{id}`

更新模型。

```json
{
  "modelName": "gpt-4.1-mini",
  "displayName": "GPT 4.1 mini",
  "temperature": 0.7,
  "maxOutputTokens": 4096,
  "connectTimeoutSeconds": 10,
  "readTimeoutSeconds": 120,
  "enabled": true,
  "isDefault": true
}
```

### `POST /api/admin/model-providers/{providerId}/models/{id}/test`

使用当前数据库配置向模型发送最小测试提示词。成功返回耗时和模型回复：

```json
{
  "durationMs": 852,
  "reply": "OK"
}
```

测试会产生一次真实模型调用及相应费用，不创建会话或消息。

## 10. 管理员代码运行配置

配置保存在 `system_config` 表（键 `runner.execution`，值为 JSON），由管理端「代码运行」页面维护。
生效方式是推拉结合：保存后服务端**立即推送**给代码运行器（立即生效），服务端启动完成后也会推一次；
运行器另外**定时拉取**作为兜底（默认每 5 分钟一次，失败先重试 3 次、之后静默 1 分钟再试），保证推送丢失时最终一致。
运行器会把收到的配置落盘到持久卷，重启后先加载它，不会退回本地文件里的旧限制。

可配置内容：执行限制（超时、输出上限、并发、CPU、内存、进程数、临时目录容量、容器运行时）、镜像策略、语言表。
不可配置内容：断网、只读根文件系统、丢弃 capabilities、非 root 运行、禁止提权——这些隔离不变量固定在运行器代码里。

配置里的 `revision` 是服务端生成的单调递增修订号，用于推拉过程中的新旧判断：运行器收到比本地旧的推送或响应会直接忽略，
避免乱序到达的旧配置把新配置改回去。提交配置时不需要（也不应该）自己填 `revision`，服务端会重算。

### `GET /api/admin/runner-config`

查询当前生效配置。`fromDatabase` 为 `false` 表示还没有保存过，返回的是内置默认值。

```json
{
  "config": {
    "limits": {
      "executionTimeoutSeconds": 12,
      "maxOutputBytes": 1000000,
      "maxConcurrent": 2,
      "cpuCores": 0.5,
      "memoryMb": 256,
      "pids": 64,
      "tmpfsSizeMb": 64,
      "runtime": ""
    },
    "imagePolicy": "check",
    "languages": [
      {
        "id": "python",
        "image": "python:3.13-alpine",
        "file": "",
        "command": "printf %s \"$RUNNER_SOURCE\" | python -",
        "aliases": ["py"]
      }
    ],
    "revision": 1789000000000
  },
  "fromDatabase": true,
  "updatedAt": "2026-09-21T13:20:11.512"
}
```

### `PUT /api/admin/runner-config`

整份替换保存，请求体与上面的 `config` 相同（`revision` 会被忽略并按服务端规则重算）。
校验失败返回 `4002`，错误消息指明具体字段。
保存成功后服务端会立即向代码运行器推送一次配置；推送失败不影响保存结果，运行器会在刷新周期内自己拉到。
语言表约束：`id` 与别名只能用小写字母、数字、下划线和短横线且不得重复；`image` 不能为空或含空白；
`file` 只能是文件名（禁止路径成分与 `{mainClass}`）；命令模板用到 `{source}` 或 `{file}` 时必须配置 `file`；
语言数量 1 到 20 种。

### `GET /api/internal/runner-config`

仅供代码运行器调用，请求头必须带 `X-Runner-Token`（与调用 `/run` 使用同一个共享令牌），否则返回 `1403`。
返回内容为上面的 `config` 部分（含 `revision`）。该路径在 `/api/internal/**` 下，不经过 Sa-Token 登录校验。
运行器侧对应的接收推送接口是 `POST /config`（同样用 `X-Runner-Token` 鉴权），已在开发文档第 9 节说明。

## 11. 常见业务错误码

| 业务码 | HTTP 状态 | 说明 |
| --- | --- | --- |
| `1001` | 400 | 参数或业务规则不正确 |
| `1002` | 409 | 邮箱已注册 |
| `1003` | 400/401 | 邮箱、密码或当前密码错误 |
| `1004` | 403 | 账号已禁用 |
| `1005` | 400 | 验证码无效或过期 |
| `1006` | 429 | 验证码发送频率超限 |
| `1007` | 503 | 邮件服务不可用 |
| `1401` | 401 | 未登录或登录状态失效 |
| `1403` | 403 | 无权访问 |
| `1404` | 404 | 用户不存在 |
| `1405` | 404 | 请求的接口路径不存在 |
| `2001` | 409 | 服务商名称重复 |
| `2002` | 409 | 模型名称重复 |
| `2003` | 503 | 服务商未配置 API Key |
| `2004` | 502 | 模型连接测试失败 |
| `2404` | 404 | 模型或服务商不存在/未启用 |
| `3404` | 404 | 会话不存在或不属于当前用户 |
| `4001` | 400 | 代码块为空或语言不受支持 |
| `4002` | 400 | 代码运行配置不合法（字段级原因见 message） |
| `4404` | 404 | 可运行消息、代码块或运行记录不存在 |
| `4502` | 502 | 内网代码运行服务不可用 |
| `1500` | 500 | 未预期的服务端错误 |

## 12. Swagger 调试步骤

1. 调用 `POST /api/auth/login`。
2. 复制响应中的 `data.token`。
3. 点击 Swagger UI 右上角 **Authorize**。
4. 只粘贴 Token，不需要手动添加 `Bearer`。
5. 模型密钥、密码、验证码和生产 Token 不得保存在 Swagger 示例或截图中。
