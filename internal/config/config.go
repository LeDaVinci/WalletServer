package config

import (
	"fmt"
	"os"
	"strconv"
	"strings"
	"time"
)

type Config struct {
	Environment          string
	Port                 int
	DatabaseURL          string
	DatabaseUser         string
	DatabasePassword     string
	DatabaseMaxPoolSize  int
	DatabaseConnTimeout  time.Duration
	SepoliaRPCURL        string
	RPCRequestTimeout    time.Duration
	AssetPriceBaseURL    string
	AssetRequestTimeout  time.Duration
	AssetCacheTTL        time.Duration
	PendingSyncEnabled   bool
	PendingSyncChainID   int64
	PendingSyncInterval  time.Duration
	PendingSyncBatchSize int
}

func Load() (Config, error) {
	port, err := intInRange("PORT", 8080, 1, 65535)
	if err != nil {
		return Config{}, err
	}
	maxPool, err := intInRange("DATABASE_MAX_POOL_SIZE", 10, 1, 100)
	if err != nil {
		return Config{}, err
	}
	connTimeout, err := millisInRange("DATABASE_CONNECTION_TIMEOUT_MILLIS", 5000, 250, 60_000)
	if err != nil {
		return Config{}, err
	}
	rpcTimeout, err := positiveMillis("RPC_REQUEST_TIMEOUT_MILLIS", 10_000)
	if err != nil {
		return Config{}, err
	}
	assetTimeout, err := positiveMillis("ASSET_PRICE_REQUEST_TIMEOUT_MILLIS", 5_000)
	if err != nil {
		return Config{}, err
	}
	assetTTLSeconds, err := positiveInt64("ASSET_PRICE_CACHE_TTL_SECONDS", 60)
	if err != nil {
		return Config{}, err
	}
	syncEnabled, err := boolValue("PENDING_SYNC_ENABLED", true)
	if err != nil {
		return Config{}, err
	}
	syncChainID, err := positiveInt64("PENDING_SYNC_CHAIN_ID", 11_155_111)
	if err != nil {
		return Config{}, err
	}
	syncInterval, err := millisInRange("PENDING_SYNC_INTERVAL_MILLIS", 15_000, 1_000, 3_600_000)
	if err != nil {
		return Config{}, err
	}
	syncBatchSize, err := intInRange("PENDING_SYNC_BATCH_SIZE", 100, 1, 500)
	if err != nil {
		return Config{}, err
	}

	databaseURL := env("DATABASE_URL", "postgres://localhost:5432/tinywallet?sslmode=disable")
	if strings.HasPrefix(databaseURL, "jdbc:postgresql://") {
		databaseURL = "postgresql://" + strings.TrimPrefix(databaseURL, "jdbc:postgresql://")
	}
	if !strings.HasPrefix(databaseURL, "postgres://") && !strings.HasPrefix(databaseURL, "postgresql://") {
		return Config{}, fmt.Errorf("DATABASE_URL must be a PostgreSQL URL")
	}

	return Config{
		Environment:          env("APP_ENV", "local"),
		Port:                 port,
		DatabaseURL:          databaseURL,
		DatabaseUser:         env("DATABASE_USER", "tinywallet"),
		DatabasePassword:     env("DATABASE_PASSWORD", "tinywallet"),
		DatabaseMaxPoolSize:  maxPool,
		DatabaseConnTimeout:  connTimeout,
		SepoliaRPCURL:        env("SEPOLIA_RPC_URL", "https://ethereum-sepolia-rpc.publicnode.com"),
		RPCRequestTimeout:    rpcTimeout,
		AssetPriceBaseURL:    env("ASSET_PRICE_BASE_URL", "https://api.coingecko.com/api/v3"),
		AssetRequestTimeout:  assetTimeout,
		AssetCacheTTL:        time.Duration(assetTTLSeconds) * time.Second,
		PendingSyncEnabled:   syncEnabled,
		PendingSyncChainID:   syncChainID,
		PendingSyncInterval:  syncInterval,
		PendingSyncBatchSize: syncBatchSize,
	}, nil
}

func env(name, fallback string) string {
	if value := os.Getenv(name); value != "" {
		return value
	}
	return fallback
}

func intInRange(name string, fallback, minimum, maximum int) (int, error) {
	value, err := strconv.Atoi(env(name, strconv.Itoa(fallback)))
	if err != nil || value < minimum || value > maximum {
		return 0, fmt.Errorf("%s must be between %d and %d", name, minimum, maximum)
	}
	return value, nil
}

func positiveInt64(name string, fallback int64) (int64, error) {
	value, err := strconv.ParseInt(env(name, strconv.FormatInt(fallback, 10)), 10, 64)
	if err != nil || value <= 0 {
		return 0, fmt.Errorf("%s must be a positive integer", name)
	}
	return value, nil
}

func positiveMillis(name string, fallback int64) (time.Duration, error) {
	value, err := positiveInt64(name, fallback)
	return time.Duration(value) * time.Millisecond, err
}

func millisInRange(name string, fallback, minimum, maximum int64) (time.Duration, error) {
	value, err := strconv.ParseInt(env(name, strconv.FormatInt(fallback, 10)), 10, 64)
	if err != nil || value < minimum || value > maximum {
		return 0, fmt.Errorf("%s must be between %d and %d", name, minimum, maximum)
	}
	return time.Duration(value) * time.Millisecond, nil
}

func boolValue(name string, fallback bool) (bool, error) {
	value, err := strconv.ParseBool(env(name, strconv.FormatBool(fallback)))
	if err != nil {
		return false, fmt.Errorf("%s must be true or false", name)
	}
	return value, nil
}
