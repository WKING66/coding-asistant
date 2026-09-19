# Swagger 接口文档

接口定义由 springdoc 根据后端代码自动生成，不再手工维护请求和响应字段清单。

## 本地访问

启动后端后访问：

- Swagger UI：`http://localhost:9123/swagger-ui.html`
- OpenAPI JSON：`http://localhost:9123/v3/api-docs`
- OpenAPI YAML：`http://localhost:9123/v3/api-docs.yaml`

## 调试受保护接口

1. 在 Swagger UI 调用 `POST /api/auth/login`。
2. 复制响应中的 `data.token`。
3. 点击页面右上角 **Authorize**，只粘贴 Token，不需要手动添加 `Bearer`。
4. 普通受保护接口需要登录 Token，`/api/admin/**` 还需要 `ADMIN` 角色。

## 环境策略

- `dev` 环境默认开启 Swagger。
- `prod` 环境默认关闭，确需开放时显式设置 `SWAGGER_ENABLED=true`。
- Swagger 页面不得填写或保存生产环境真实密码、验证码或模型密钥。

接口以 Swagger 中的实时定义为准。流式聊天使用 `text/event-stream`，依次返回 `meta`、`delta`、`done` 或 `error` 事件；尚未实现的代码运行接口不会出现在 Swagger 中。
