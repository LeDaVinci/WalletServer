# TinyWallet Server

TinyWallet 的 Go 后端，使用标准库 `net/http`、`database/sql` 和 PostgreSQL。

## 结构

```text
cmd/server/main.go                 显式启动入口、依赖组装、优雅关闭
internal/api/router.go             路由与健康检查
internal/config/config.go          环境变量配置
internal/database/                 连接池与嵌入式 SQL Migration
internal/httpx/                    JSON、错误处理、日志中间件
internal/rpc/                      Ethereum JSON-RPC Proxy 和 Receipt Provider
internal/transaction/              交易模型、Repository、HTTP Handler、后台同步
internal/asset/                    ETH 价格上游、缓存与 HTTP Handler
```

## 当前能力

- Go 1.24、`net/http`
- JSON 请求与统一错误响应
- 请求日志和 Request ID
- Ethereum Sepolia JSON-RPC Proxy
- RPC 方法白名单、128 KiB 请求体限制、上游超时和错误映射
- PostgreSQL、`database/sql` 连接池、pgx Driver
- 启动时 SQL Migration，兼容已有 Flyway V1 数据库
- 交易幂等写入、详情查询、地址分页查询
- Pending 交易后台轮询和 Receipt 状态同步
- CoinGecko ETH/USD 价格、60 秒缓存和过期缓存降级
- `/health` 存活检查和 `/ready` 数据库就绪检查
- SIGINT/SIGTERM 优雅关闭
- 单元测试和可选 PostgreSQL 集成测试
- 多阶段 Docker 构建

## 本地运行

需要 Go 1.24 和 Docker。

```bash
docker compose up -d postgres
go run ./cmd/server
```

默认监听 `http://localhost:8080`。

```bash
curl http://localhost:8080/api/v1/health
curl http://localhost:8080/api/v1/ready
```

## RPC Proxy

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

## 交易 API

```bash
curl http://localhost:8080/api/v1/transactions \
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

```bash
curl 'http://localhost:8080/api/v1/transactions?chainId=11155111&address=0x1111111111111111111111111111111111111111&page=1&pageSize=20'
curl 'http://localhost:8080/api/v1/transactions/0x0000000000000000000000000000000000000000000000000000000000000001?chainId=11155111'
```

## 资产 API

```bash
curl 'http://localhost:8080/api/v1/assets/native?chainId=11155111&currency=usd'
```

## 测试

```bash
go test ./...
```

执行真实 PostgreSQL 并发集成测试：

```bash
docker compose up -d postgres
TEST_DATABASE_URL='postgres://tinywallet:tinywallet@localhost:5432/tinywallet?sslmode=disable' go test ./internal/transaction -run Postgres -count=1
```

## Docker

```bash
docker compose up --build
```

API 暴露在 `http://localhost:18080`。

## 环境变量

| 名称 | 默认值 | 作用 |
| --- | --- | --- |
| `PORT` | `8080` | HTTP 监听端口 |
| `API_PORT` | `18080` | Docker Compose 宿主机端口 |
| `APP_ENV` | `local` | 环境标识 |
| `DATABASE_URL` | `postgres://localhost:5432/tinywallet?sslmode=disable` | PostgreSQL URL |
| `DATABASE_USER` | `tinywallet` | URL 未包含用户时使用 |
| `DATABASE_PASSWORD` | `tinywallet` | URL 未包含密码时使用 |
| `DATABASE_MAX_POOL_SIZE` | `10` | 最大数据库连接数，范围 1–100 |
| `DATABASE_CONNECTION_TIMEOUT_MILLIS` | `5000` | 初始连接超时 |
| `SEPOLIA_RPC_URL` | PublicNode Sepolia | Ethereum RPC URL |
| `RPC_REQUEST_TIMEOUT_MILLIS` | `10000` | RPC 请求超时 |
| `ASSET_PRICE_BASE_URL` | CoinGecko API | 价格 API 地址 |
| `ASSET_PRICE_REQUEST_TIMEOUT_MILLIS` | `5000` | 价格请求超时 |
| `ASSET_PRICE_CACHE_TTL_SECONDS` | `60` | 价格缓存 TTL |
| `PENDING_SYNC_ENABLED` | `true` | 是否启动 Pending 同步 |
| `PENDING_SYNC_CHAIN_ID` | `11155111` | 同步链 ID |
| `PENDING_SYNC_INTERVAL_MILLIS` | `15000` | 同步间隔 |
| `PENDING_SYNC_BATCH_SIZE` | `100` | 单批处理数量 |
