package config

import (
	"testing"
	"time"
)

func TestLoadDefaults(t *testing.T) {
	clearEnvironment(t)
	config, err := Load()
	if err != nil {
		t.Fatal(err)
	}
	if config.Port != 8080 || config.DatabaseMaxPoolSize != 10 {
		t.Fatalf("unexpected defaults: %+v", config)
	}
	if config.PendingSyncChainID != 11_155_111 || config.PendingSyncInterval != 15*time.Second {
		t.Fatalf("unexpected sync defaults: %+v", config)
	}
}

func TestLoadRejectsInvalidPoolSize(t *testing.T) {
	clearEnvironment(t)
	t.Setenv("DATABASE_MAX_POOL_SIZE", "0")
	if _, err := Load(); err == nil {
		t.Fatal("expected invalid pool size error")
	}
}

func clearEnvironment(t *testing.T) {
	t.Helper()
	for _, name := range []string{
		"PORT", "APP_ENV", "DATABASE_URL", "DATABASE_USER", "DATABASE_PASSWORD",
		"DATABASE_MAX_POOL_SIZE", "DATABASE_CONNECTION_TIMEOUT_MILLIS", "SEPOLIA_RPC_URL",
		"RPC_REQUEST_TIMEOUT_MILLIS", "ASSET_PRICE_BASE_URL", "ASSET_PRICE_REQUEST_TIMEOUT_MILLIS",
		"ASSET_PRICE_CACHE_TTL_SECONDS", "PENDING_SYNC_ENABLED", "PENDING_SYNC_CHAIN_ID",
		"PENDING_SYNC_INTERVAL_MILLIS", "PENDING_SYNC_BATCH_SIZE",
	} {
		t.Setenv(name, "")
	}
}
