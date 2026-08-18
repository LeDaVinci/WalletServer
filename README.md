# TinyWallet Server

TinyWallet 的 Kotlin/Ktor 后端。Chapter 6 按 `RPC Proxy → PostgreSQL/Exposed → 缓存与链上历史` 顺序演进。

## 当前能力

- Ktor 3 + Netty 服务骨架
- Kotlinx Serialization JSON
- 请求日志与统一错误响应
- 健康检查
- Ktor 集成测试
- Fat JAR 与 Docker 构建

## 本地运行

需要 JDK 17。

```bash
./gradlew run
```

验证：

```bash
curl http://localhost:8080/api/v1/health
```

响应：

```json
{
  "status": "ok",
  "service": "tinywallet-server",
  "version": "0.1.0",
  "environment": "local"
}
```

## 测试

```bash
./gradlew test
```

## Docker

```bash
docker compose up --build
```

## 环境变量

| 名称 | 默认值 | 作用 |
| --- | --- | --- |
| `PORT` | `8080` | HTTP 监听端口 |
| `APP_ENV` | `local` | 运行环境标识 |

## 下一步

1. 实现受控的 Ethereum JSON-RPC Proxy。
2. 接入 PostgreSQL、HikariCP、Exposed 和数据库迁移。
3. 增加资产元数据、缓存和链上交易历史。
