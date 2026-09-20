package asset

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"net"
	"net/http"
	"net/url"
	"strings"
	"sync"
	"time"

	"github.com/shopspring/decimal"
)

const sepoliaChainID int64 = 11_155_111

var ErrUpstream = errors.New("asset price upstream unavailable")

type Price struct {
	Value     decimal.Decimal
	Currency  string
	UpdatedAt time.Time
}

type PriceProvider interface {
	EthereumUSDPrice(context.Context) (Price, error)
}

type CoinGeckoProvider struct {
	baseURL    string
	httpClient *http.Client
	now        func() time.Time
}

func NewCoinGeckoProvider(baseURL string, timeout time.Duration) *CoinGeckoProvider {
	transport := http.DefaultTransport.(*http.Transport).Clone()
	transport.DialContext = (&net.Dialer{Timeout: min(timeout, 5*time.Second), KeepAlive: 30 * time.Second}).DialContext
	transport.ResponseHeaderTimeout = timeout
	return &CoinGeckoProvider{
		baseURL:    strings.TrimRight(baseURL, "/"),
		httpClient: &http.Client{Transport: transport, Timeout: timeout},
		now:        time.Now,
	}
}

func (p *CoinGeckoProvider) Close() { p.httpClient.CloseIdleConnections() }

func (p *CoinGeckoProvider) EthereumUSDPrice(ctx context.Context) (Price, error) {
	endpoint, err := url.Parse(p.baseURL + "/simple/price")
	if err != nil {
		return Price{}, fmt.Errorf("%w: invalid base URL", ErrUpstream)
	}
	query := endpoint.Query()
	query.Set("ids", "ethereum")
	query.Set("vs_currencies", "usd")
	query.Set("include_last_updated_at", "true")
	endpoint.RawQuery = query.Encode()
	request, err := http.NewRequestWithContext(ctx, http.MethodGet, endpoint.String(), nil)
	if err != nil {
		return Price{}, fmt.Errorf("%w: %v", ErrUpstream, err)
	}
	response, err := p.httpClient.Do(request)
	if err != nil {
		return Price{}, fmt.Errorf("%w: %v", ErrUpstream, err)
	}
	defer response.Body.Close()
	if response.StatusCode < 200 || response.StatusCode >= 300 {
		return Price{}, fmt.Errorf("%w: HTTP %d", ErrUpstream, response.StatusCode)
	}
	var body struct {
		Ethereum struct {
			USD           json.Number `json:"usd"`
			LastUpdatedAt *int64      `json:"last_updated_at"`
		} `json:"ethereum"`
	}
	decoder := json.NewDecoder(response.Body)
	decoder.UseNumber()
	if err := decoder.Decode(&body); err != nil || body.Ethereum.USD == "" {
		return Price{}, fmt.Errorf("%w: invalid response", ErrUpstream)
	}
	value, err := decimal.NewFromString(body.Ethereum.USD.String())
	if err != nil || value.IsNegative() {
		return Price{}, fmt.Errorf("%w: invalid USD price", ErrUpstream)
	}
	updatedAt := p.now().UTC()
	if body.Ethereum.LastUpdatedAt != nil {
		updatedAt = time.Unix(*body.Ethereum.LastUpdatedAt, 0).UTC()
	}
	return Price{Value: value, Currency: "USD", UpdatedAt: updatedAt}, nil
}

type Service struct {
	provider PriceProvider
	ttl      time.Duration
	now      func() time.Time
	mutex    sync.Mutex
	cache    *cachedPrice
}

type cachedPrice struct {
	price     Price
	fetchedAt time.Time
}

type NativeAssetResponse struct {
	ChainID        int64  `json:"chainId"`
	Name           string `json:"name"`
	Symbol         string `json:"symbol"`
	Decimals       int    `json:"decimals"`
	Price          string `json:"price"`
	Currency       string `json:"currency"`
	PriceUpdatedAt string `json:"priceUpdatedAt"`
	PriceStale     bool   `json:"priceStale"`
}

func NewService(provider PriceProvider, ttl time.Duration) *Service {
	return &Service{provider: provider, ttl: ttl, now: time.Now}
}

func (s *Service) NativeAsset(ctx context.Context, chainID int64, currency string) (NativeAssetResponse, error) {
	if chainID != sepoliaChainID {
		return NativeAssetResponse{}, errors.New("Unsupported chainId")
	}
	if !strings.EqualFold(currency, "usd") {
		return NativeAssetResponse{}, errors.New("Unsupported currency")
	}
	s.mutex.Lock()
	defer s.mutex.Unlock()
	if s.cache != nil && s.isFresh(*s.cache) {
		return toResponse(s.cache.price, false), nil
	}
	price, err := s.provider.EthereumUSDPrice(ctx)
	if err != nil {
		if s.cache != nil {
			return toResponse(s.cache.price, true), nil
		}
		return NativeAssetResponse{}, err
	}
	s.cache = &cachedPrice{price: price, fetchedAt: s.now().UTC()}
	return toResponse(price, false), nil
}

func (s *Service) isFresh(cache cachedPrice) bool {
	return s.now().Sub(cache.fetchedAt) <= s.ttl
}

func toResponse(price Price, stale bool) NativeAssetResponse {
	return NativeAssetResponse{
		ChainID: sepoliaChainID, Name: "Ethereum", Symbol: "ETH", Decimals: 18,
		Price: price.Value.String(), Currency: price.Currency,
		PriceUpdatedAt: price.UpdatedAt.UTC().Format(time.RFC3339Nano), PriceStale: stale,
	}
}
