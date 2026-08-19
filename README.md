# TinyWallet Server

TinyWallet 的 Kotlin/Ktor 后端。Chapter 6 按 `RPC Proxy → PostgreSQL/Exposed → 缓存与链上历史` 顺序演进。

## 当前能力

- Ktor 3 + Netty 服务骨架
- Kotlinx Serialization JSON
- 请求日志与统一错误响应
- 健康检查
- 受控的 Ethereum Sepolia JSON-RPC Proxy
- RPC 方法白名单、128 KiB 请求体限制、上游超时和错误映射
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

RPC Proxy：

```bash
curl http://localhost:8080/api/v1/rpc/ethereum/sepolia \
  -H 'Content-Type: application/json' \
  -d '{"jsonrpc":"2.0","method":"eth_chainId","params":[],"id":1}'
```

允许的方法：

- `eth_chainId`
- `eth_getBalance`
- `eth_getTransactionCount`
- `eth_estimateGas`
- `eth_maxPriorityFeePerGas`
- `eth_getBlockByNumber`
- `eth_sendRawTransaction`
- `eth_getTransactionReceipt`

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
| `SEPOLIA_RPC_URL` | `https://ethereum-sepolia-rpc.publicnode.com` | Sepolia 上游 RPC |
| `RPC_REQUEST_TIMEOUT_MILLIS` | `10000` | 上游请求超时 |

## 下一步

1. 接入 PostgreSQL、HikariCP、Exposed 和数据库迁移。
2. 实现交易历史持久化与 Pending 状态同步。
3. 增加资产元数据和缓存。
