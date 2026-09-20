package main

import (
	"context"
	"errors"
	"fmt"
	"log/slog"
	"net/http"
	"os"
	"os/signal"
	"sync"
	"syscall"
	"time"

	"github.com/hang-wang/tinywallet-server/internal/api"
	"github.com/hang-wang/tinywallet-server/internal/asset"
	"github.com/hang-wang/tinywallet-server/internal/config"
	"github.com/hang-wang/tinywallet-server/internal/database"
	"github.com/hang-wang/tinywallet-server/internal/rpc"
	"github.com/hang-wang/tinywallet-server/internal/transaction"
)

func main() {
	if err := run(); err != nil {
		slog.Error("server stopped", "error", err)
		os.Exit(1)
	}
}

func run() error {
	// 1. 读取环境变量；配置非法时直接停止启动。
	cfg, err := config.Load()
	if err != nil {
		return fmt.Errorf("load configuration: %w", err)
	}
	rootContext, stopSignals := signal.NotifyContext(context.Background(), syscall.SIGINT, syscall.SIGTERM)
	defer stopSignals()

	// 2. 创建数据库连接池并执行尚未应用的 Migration。
	db, err := database.Open(rootContext, cfg)
	if err != nil {
		return err
	}
	defer db.Close()

	// 3. 创建两个只向外发请求的 HTTP Client，它们不监听端口。
	rpcClient := rpc.NewClient(cfg.SepoliaRPCURL, cfg.RPCRequestTimeout)
	defer rpcClient.Close()
	priceProvider := asset.NewCoinGeckoProvider(cfg.AssetPriceBaseURL, cfg.AssetRequestTimeout)
	defer priceProvider.Close()

	// 4. 显式组装 Repository、业务服务和 HTTP Handler。
	repository := transaction.NewPostgresRepository(db)
	transactionHandler := transaction.NewHandler(repository)
	rpcHandler := rpc.NewHandler(rpcClient)
	assetHandler := asset.NewHandler(asset.NewService(priceProvider, cfg.AssetCacheTTL))

	// 5. 启动独立于 HTTP 请求的 Pending 交易同步 Goroutine。
	syncContext, cancelSync := context.WithCancel(rootContext)
	var backgroundTasks sync.WaitGroup
	synchronizer := transaction.NewSynchronizer(repository, rpc.NewReceiptProvider(rpcClient), cfg.PendingSyncChainID, cfg.PendingSyncBatchSize)
	transaction.StartSync(syncContext, &backgroundTasks, synchronizer, transaction.SyncConfig{
		Enabled: cfg.PendingSyncEnabled, ChainID: cfg.PendingSyncChainID,
		Interval: cfg.PendingSyncInterval, BatchSize: cfg.PendingSyncBatchSize,
	})

	// 6. 创建真正监听 TCP 端口的 HTTP Server。
	server := &http.Server{
		Addr:              fmt.Sprintf(":%d", cfg.Port),
		Handler:           api.NewRouter(cfg, db, rpcHandler, transactionHandler, assetHandler),
		ReadHeaderTimeout: 5 * time.Second,
		IdleTimeout:       60 * time.Second,
		MaxHeaderBytes:    16 << 10,
	}
	serverErrors := make(chan error, 1)
	go func() {
		slog.Info("HTTP server started", "address", server.Addr, "environment", cfg.Environment)
		// ListenAndServe 内部执行 bind、listen、accept 和请求分发。
		serverErrors <- server.ListenAndServe()
	}()

	select {
	case <-rootContext.Done():
		slog.Info("shutdown signal received")
	case err := <-serverErrors:
		if !errors.Is(err, http.ErrServerClosed) {
			cancelSync()
			backgroundTasks.Wait()
			return fmt.Errorf("serve HTTP: %w", err)
		}
	}

	// 7. 收到 SIGINT/SIGTERM 后停止后台任务，并等待正在处理的请求结束。
	cancelSync()
	shutdownContext, cancelShutdown := context.WithTimeout(context.Background(), 10*time.Second)
	defer cancelShutdown()
	shutdownError := server.Shutdown(shutdownContext)
	backgroundTasks.Wait()
	return shutdownError
}
