# AI 编程助手接口文档

> 文档版本：0.1  
> 对应实现：`main` 分支  
> 当前范围：健康检查、邮箱认证、管理员用户管理

## 1. 通用约定

- 开发环境地址：`http://localhost:9123`
- API 前缀：`/api`
- 请求和普通响应格式：`application/json`
- 除公开接口外，请求必须携带：`Authorization: Bearer <token>`
- Token 默认有效期 7 天，连续 2 小时无操作后失效。
- 时间字段使用 ISO 8601 格式。

成功响应：

```json
{
  "code": 0,
  "message": "ok",
  "data": {}
}
```

当接口没有返回数据时，`data` 字段可能省略。失败响应：

```json
{
  "code": 1001,
  "message": "请求参数不正确"
}
```

客户端必须同时检查 HTTP 状态码和业务 `code`；只有 HTTP 请求成功且 `code` 为 `0` 才视为成功。

## 2. 鉴权范围

| 接口范围 | 权限 |
| --- | --- |
| `GET /api/system/health` | 公开 |
| `POST /api/auth/email-code` | 公开 |
| `POST /api/auth/register` | 公开 |
| `POST /api/auth/login` | 公开 |
| 其他 `/api/**` | 已登录用户 |
| `/api/admin/**` | `ADMIN` 角色 |

## 3. 数据结构

### 3.1 CurrentUser

```json
{
  "id": 1,
  "email": "user@example.com",
  "role": "USER",
  "mustChangePassword": false
}
```

`role` 可取 `USER`、`ADMIN`。

### 3.2 ManagedUser

```json
{
  "id": 1,
  "email": "user@example.com",
  "role": "USER",
  "status": "ACTIVE",
  "mustChangePassword": false,
  "createdAt": "2026-09-19T15:00:00"
}
```

`status` 可取 `ACTIVE`、`DISABLED`。

## 4. 系统接口

### 4.1 健康检查

`GET /api/system/health`

无需鉴权。

响应示例：

```json
{
  "code": 0,
  "message": "ok",
  "data": {
    "application": "coding-assistant-server",
    "status": "UP",
    "timestamp": "2026-09-19T07:00:00Z"
  }
}
```

## 5. 认证接口

### 5.1 发送注册验证码

`POST /api/auth/email-code`

请求体：

```json
{
  "email": "user@example.com"
}
```

规则：

- 验证码为 6 位数字，有效期 5 分钟。
- 同一邮箱 60 秒内不可重复发送。
- 同一来源 IP 在 10 分钟内最多发送 10 次。
- 邮箱已注册时返回 `1002`。

成功响应：

```json
{
  "code": 0,
  "message": "ok"
}
```

### 5.2 注册

`POST /api/auth/register`

请求体：

```json
{
  "email": "user@example.com",
  "password": "example-password",
  "code": "123456"
}
```

密码长度必须为 8 至 72 个 UTF-8 字节。注册接口固定创建 `USER`，不接受角色字段。

成功响应：

```json
{
  "code": 0,
  "message": "ok",
  "data": {
    "token": "<token>",
    "user": {
      "id": 2,
      "email": "user@example.com",
      "role": "USER",
      "mustChangePassword": false
    }
  }
}
```

### 5.3 登录

`POST /api/auth/login`

请求体只包含邮箱和密码，不需要邮箱验证码：

```json
{
  "email": "user@example.com",
  "password": "example-password"
}
```

成功响应与注册接口相同。客户端应保存 `data.token`，后续通过 `Authorization` 请求头发送。

### 5.4 获取当前用户

`GET /api/auth/me`

需要登录。成功时 `data` 为 `CurrentUser`。

### 5.5 修改密码

`POST /api/auth/password`

需要登录。

```json
{
  "currentPassword": "old-password",
  "newPassword": "new-password"
}
```

新密码不能与当前密码相同。初始管理员或后台新建的管理员修改成功后，`mustChangePassword` 变为 `false`。成功时 `data` 为更新后的 `CurrentUser`。

### 5.6 退出登录

`POST /api/auth/logout`

需要登录。成功后当前 Token 失效。

## 6. 管理员用户接口

以下接口均需要 `ADMIN` 角色。

### 6.1 分页查询用户

`GET /api/admin/users`

查询参数：

| 参数 | 类型 | 必填 | 默认值 | 限制 |
| --- | --- | --- | --- | --- |
| `page` | integer | 否 | `1` | 最小为 1 |
| `pageSize` | integer | 否 | `20` | 1–100 |
| `keyword` | string | 否 | 空字符串 | 按邮箱模糊搜索，最多 255 字符 |

请求示例：

```http
GET /api/admin/users?page=1&pageSize=20&keyword=example.com
Authorization: Bearer <token>
```

响应示例：

```json
{
  "code": 0,
  "message": "ok",
  "data": {
    "items": [
      {
        "id": 2,
        "email": "user@example.com",
        "role": "USER",
        "status": "ACTIVE",
        "mustChangePassword": false,
        "createdAt": "2026-09-19T15:00:00"
      }
    ],
    "total": 1,
    "page": 1,
    "pageSize": 20
  }
}
```

分页由 MyBatis-Plus 物理分页插件执行。

### 6.2 创建管理员

`POST /api/admin/users/admins`

```json
{
  "email": "admin2@example.com",
  "password": "initial-password"
}
```

创建的账号角色固定为 `ADMIN`、状态为 `ACTIVE`，并设置 `mustChangePassword=true`。成功时 `data` 为 `ManagedUser`。

### 6.3 启用或禁用普通用户

`PATCH /api/admin/users/{id}/status`

```json
{
  "status": "DISABLED"
}
```

- `status` 只能是 `ACTIVE` 或 `DISABLED`。
- 此接口只能修改普通用户，不能禁用或启用管理员。
- 禁用普通用户时，其现有登录状态会立即失效。
- 成功时 `data` 为更新后的 `ManagedUser`。

## 7. 错误码

| HTTP 状态 | 业务码 | 含义 |
| --- | ---: | --- |
| 400 | `1001` | 参数或业务规则不正确 |
| 409 | `1002` | 邮箱已经注册 |
| 401 / 400 | `1003` | 邮箱、密码或当前密码错误 |
| 403 | `1004` | 账号已禁用 |
| 400 | `1005` | 验证码无效或已过期 |
| 429 | `1006` | 验证码发送过于频繁 |
| 503 | `1007` | 邮件服务暂不可用 |
| 401 | `1401` | 未登录或登录状态无效 |
| 403 | `1403` | 没有接口访问权限 |
| 404 | `1404` | 用户不存在 |
| 500 | `1500` | 未预期的服务端错误 |

## 8. 尚未开放的接口

模型配置、会话历史、Spring AI 流式聊天及代码运行接口仍在开发中。其目标行为见[需求文档](requirements.md)，实际路径和字段以实现后更新的本文档为准。
