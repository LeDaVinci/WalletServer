# TinyWallet Server

TinyWallet 的 Kotlin/Ktor 后端。Chapter 6 按 `RPC Proxy → PostgreSQL/Exposed → 缓存与链上历史` 顺序演进。

## 当前能力

- Ktor 3 + Netty 服务骨架
- Kotlinx Serialization JSON
- 请求日志与统一错误响应
- 健康检查
- 受控的 Ethereum Sepolia JSON-RPC Proxy
- RPC 方法白名单、128 KiB 请求体限制、上游超时和错误映射
- PostgreSQL 17、HikariCP 连接池与 Exposed JDBC
- Flyway 启动迁移与交易表基础结构
- 基于 Exposed 的交易 Repository
- 交易记录幂等写入、详情查询与地址分页查询 API
- Pending 交易后台轮询、Receipt 解析及 Confirmed/Failed 状态同步
- Sepolia ETH 资产元数据与 USD 市场价格 API
- CoinGecko 价格上游、60 秒请求缓存与上游异常时的过期缓存降级
- 单笔同步失败隔离、批次轮转和服务重启恢复
- 存活检查 `/health` 与数据库就绪检查 `/ready`
- Ktor 集成测试
- Fat JAR 与 Docker 构建

## 本地运行

需要 JDK 17 和 Docker。

```bash
docker compose up -d postgres
PORT=18080 ./gradlew run
```

验证：

```bash
curl http://localhost:18080/api/v1/health
curl http://localhost:18080/api/v1/ready
```

响应：

```json
{
  "status": "ok",
  "service": "tinywallet-server",
  "version": "0.6.0",
  "environment": "local"
}
```

数据库正常时 `/ready` 返回：

```json
{
  "status": "ready",
  "service": "tinywallet-server",
  "version": "0.6.0",
  "environment": "local",
  "database": "up"
}
```

RPC Proxy：

```bash
curl http://localhost:18080/api/v1/rpc/ethereum/sepolia \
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

## 交易记录 API

记录已广播的交易。地址和交易哈希会统一保存为小写；`valueWei` 与 `nonce` 使用十进制字符串，避免 JSON 数字精度丢失。重复写入相同数据返回原记录，交易哈希相同但字段不一致时返回 `409 Conflict`。

```bash
curl http://localhost:18080/api/v1/transactions \
  -H 'Content-Type: application/json' \
  -d '{
    "chainId": 11155111,
    "transactionHash": "0x0000000000000000000000000000000000000000000000000000000000000001",
    "fromAddress": "0x1111111111111111111111111111111111111111",
    "toAddress": "0x2222222222222222222222222222222222222222",
    "valueWei": "10000000000000000",
    "nonce": "1"
  }'
```

查询地址交易：

```bash
curl 'http://localhost:18080/api/v1/transactions?chainId=11155111&address=0x1111111111111111111111111111111111111111&page=1&pageSize=20'
```

可选参数 `status` 支持 `PENDING`、`CONFIRMED`、`FAILED`，`pageSize` 最大为 `100`。

查询交易详情：

```bash
curl 'http://localhost:18080/api/v1/transactions/0x0000000000000000000000000000000000000000000000000000000000000001?chainId=11155111'
```

Server 仅存储公开的链上交易元数据，不接收助记词、私钥或签名原文。

## 资产 API

```bash
curl 'http://localhost:18080/api/v1/assets/native?chainId=11155111&currency=usd'
```

返回 ETH 名称、符号、精度、USD 价格、价格更新时间和 `priceStale`。价格在内存缓存 60 秒；上游失败且存在历史缓存时返回缓存并标记 `priceStale=true`。

## 测试

```bash
./gradlew test
```

## Docker

```bash
docker compose up --build
```

PostgreSQL 数据保存在 `postgres_data` Volume。仅在确认不需要本地数据时重置：

```bash
docker compose down --volumes
```

Flyway 在 Server 启动时自动执行 `src/main/resources/db/migration` 中尚未应用的迁移。已应用的迁移不能修改，应通过新的版本文件继续演进。

## 环境变量

| 名称 | 默认值 | 作用 |
| --- | --- | --- |
| `PORT` | `8080` | HTTP 监听端口 |
| `API_PORT` | `18080` | Docker Compose 暴露到宿主机的 API 端口 |
| `APP_ENV` | `local` | 运行环境标识 |
| `DATABASE_URL` | `jdbc:postgresql://localhost:5432/tinywallet` | PostgreSQL JDBC 地址 |
| `DATABASE_USER` | `tinywallet` | PostgreSQL 用户名 |
| `DATABASE_PASSWORD` | `tinywallet` | PostgreSQL 密码，仅用于本地默认值 |
| `DATABASE_MAX_POOL_SIZE` | `10` | 最大数据库连接数，范围 1–100 |
| `DATABASE_CONNECTION_TIMEOUT_MILLIS` | `5000` | 获取连接超时，范围 250–60000 ms |
| `SEPOLIA_RPC_URL` | `https://ethereum-sepolia-rpc.publicnode.com` | Sepolia 上游 RPC |
| `RPC_REQUEST_TIMEOUT_MILLIS` | `10000` | 上游请求超时 |
| `ASSET_PRICE_BASE_URL` | `https://api.coingecko.com/api/v3` | CoinGecko Public API 地址 |
| `ASSET_PRICE_REQUEST_TIMEOUT_MILLIS` | `5000` | 价格上游请求超时 |
| `ASSET_PRICE_CACHE_TTL_SECONDS` | `60` | 价格内存缓存有效期 |
| `PENDING_SYNC_ENABLED` | `true` | 是否启动 Pending 交易同步 |
| `PENDING_SYNC_CHAIN_ID` | `11155111` | 同步的链 ID，默认 Sepolia |
| `PENDING_SYNC_INTERVAL_MILLIS` | `15000` | 同步间隔，范围 1000–3600000 ms |
| `PENDING_SYNC_BATCH_SIZE` | `100` | 每批最多处理的交易数，范围 1–500 |

## 下一步

1. 增加 Server CI。
2. 增加生产环境限流、指标与告警。
3. 为 ERC-20 扩展资产目录。
