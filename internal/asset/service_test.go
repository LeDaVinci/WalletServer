package asset

import (
	"context"
	"errors"
	"testing"
	"time"

	"github.com/shopspring/decimal"
)

type stubPriceProvider struct {
	price Price
	err   error
	calls int
}

func (s *stubPriceProvider) EthereumUSDPrice(context.Context) (Price, error) {
	s.calls++
	return s.price, s.err
}

func TestServiceCachesPrice(t *testing.T) {
	now := time.Date(2026, 9, 18, 10, 0, 0, 0, time.UTC)
	provider := &stubPriceProvider{price: Price{Value: decimal.RequireFromString("3500.50"), Currency: "USD", UpdatedAt: now}}
	service := NewService(provider, time.Minute)
	service.now = func() time.Time { return now }
	first, err := service.NativeAsset(context.Background(), sepoliaChainID, "usd")
	if err != nil {
		t.Fatal(err)
	}
	second, err := service.NativeAsset(context.Background(), sepoliaChainID, "USD")
	if err != nil {
		t.Fatal(err)
	}
	if provider.calls != 1 || first.Price != "3500.5" || second.PriceStale {
		t.Fatalf("unexpected cache behavior: calls=%d first=%+v second=%+v", provider.calls, first, second)
	}
}

func TestServiceFallsBackToStalePrice(t *testing.T) {
	now := time.Date(2026, 9, 18, 10, 0, 0, 0, time.UTC)
	provider := &stubPriceProvider{price: Price{Value: decimal.NewFromInt(3500), Currency: "USD", UpdatedAt: now}}
	service := NewService(provider, time.Second)
	service.now = func() time.Time { return now }
	if _, err := service.NativeAsset(context.Background(), sepoliaChainID, "usd"); err != nil {
		t.Fatal(err)
	}
	now = now.Add(2 * time.Second)
	provider.err = ErrUpstream
	result, err := service.NativeAsset(context.Background(), sepoliaChainID, "usd")
	if err != nil {
		t.Fatal(err)
	}
	if !result.PriceStale || !errors.Is(provider.err, ErrUpstream) {
		t.Fatalf("expected stale result: %+v", result)
	}
}
