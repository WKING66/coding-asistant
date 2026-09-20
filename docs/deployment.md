# Linux 生产部署

## 1. 前置条件

- 64 位 Linux 服务器，建议 4 CPU、8 GB 内存以上。
- Docker Engine 27+ 和 Docker Compose v2。
- 已解析到服务器的域名和有效 HTTPS 证书。
- 服务器只对外开放 80/443；MySQL、Redis、Java 后端和 Runner 不映射宿主机端口。

## 2. 准备配置

```bash
cp .env.example .env
chmod 600 .env
```

替换 `.env` 中的全部 `REPLACE_*` 占位符。建议生成方式：

```bash
openssl rand -hex 32                 # 数据库、Redis 和 Runner 独立密码
openssl rand -base64 32              # CONFIG_ENCRYPTION_KEY
```

`RUNNER_TOKEN` 只在 Java 后端和内网 Runner 之间使用。不得将 `.env`、邮箱密码或模型密钥提交到 Git。

## 3. 构建与启动

```bash
docker compose --env-file .env config --quiet
docker compose --env-file .env build
docker compose --env-file .env up -d
docker compose ps
```

Runner 首次启动会通过 Docker Engine 拉取 Java、Python 和 Node.js 运行镜像。在镜像就绪前 Runner 不会通过健康检查，业务服务也不会提前启动。

MySQL 初始化脚本只在空数据目录执行。已有环境需按发布说明手动执行 `deploy/mysql/upgrade/` 中的增量 SQL。

## 4. 初始管理员

1. 复制 `deploy/mysql/production-admin.example.sql` 为已忽略的 `production-admin.sql`。
2. 在可信环境中为临时密码生成 BCrypt cost 12 哈希。
3. 替换邮箱和哈希占位符，再执行：

```bash
docker compose exec -T mysql sh -c 'mysql -uroot -p"$MYSQL_ROOT_PASSWORD" coding_assistant' < deploy/mysql/production-admin.sql
```

4. 删除服务器上的 `production-admin.sql`。管理员首次登录后会被强制修改临时密码。

凭据文件和私有 SQL 必须设置为 `600`，且不得放入仓库目录的 Git 跟踪范围。若由容器生成文件，先把文件所有权改回部署用户再保存。

## 5. HTTPS

Compose 中的 Web 容器在 `${HTTP_PORT}` 提供 HTTP，并已代理 `/api` 和 SSE。生产环境应使用宿主机 Nginx、云负载均衡或 CDN 终止 TLS，再转发到 `127.0.0.1:${HTTP_PORT}`。

必须保留以下代理行为：

```nginx
proxy_http_version 1.1;
proxy_buffering off;
proxy_read_timeout 180s;
proxy_set_header X-Forwarded-Proto https;
proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
```

HTTP 端口应全部 301 跳转 HTTPS。证书由 Certbot 或云证书服务续期，不放入仓库和容器镜像。

## 6. 健康检查与运维

```bash
curl --fail https://your-domain.example/api/system/health
docker compose ps
docker compose logs --tail=200 server runner
```

Compose 使用 `/api/system/health` 作为后端存活探针。Actuator 的聚合健康状态会包含 SMTP；邮件服务未配置或临时不可用时可能返回 `503`，但不应阻止登录、聊天和管理功能启动。

SMTP 587 端口通常使用 `MAIL_STARTTLS=true`、`MAIL_SSL=false`；QQ 邮箱等 465 端口使用 `MAIL_STARTTLS=false`、`MAIL_SSL=true`。账号和授权码只能写入服务器私有 `.env` 或部署平台密钥变量。

升级时先备份 MySQL 数据卷，再执行：

```bash
git pull --ff-only
docker compose --env-file .env build
docker compose --env-file .env up -d
```

日志和截图不得包含 `.env`、Token、验证码、API Key 或完整用户提示词。
