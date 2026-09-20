package api

import (
	"context"
	"database/sql"
	"net/http"
	"time"

	"github.com/hang-wang/tinywallet-server/internal/asset"
	"github.com/hang-wang/tinywallet-server/internal/config"
	"github.com/hang-wang/tinywallet-server/internal/httpx"
	"github.com/hang-wang/tinywallet-server/internal/rpc"
	"github.com/hang-wang/tinywallet-server/internal/transaction"
)

const serviceVersion = "0.6.0"

type healthResponse struct {
	Status      string `json:"status"`
	Service     string `json:"service"`
	Version     string `json:"version"`
	Environment string `json:"environment"`
	Database    string `json:"database,omitempty"`
}

func NewRouter(cfg config.Config, db *sql.DB, rpcHandler *rpc.Handler, transactionHandler *transaction.Handler, assetHandler *asset.Handler) http.Handler {
	mux := http.NewServeMux()
	mux.HandleFunc("GET /api/v1/health", func(w http.ResponseWriter, _ *http.Request) {
		httpx.WriteJSON(w, http.StatusOK, healthResponse{Status: "ok", Service: "tinywallet-server", Version: serviceVersion, Environment: cfg.Environment})
	})
	mux.HandleFunc("GET /api/v1/ready", func(w http.ResponseWriter, r *http.Request) {
		ctx, cancel := context.WithTimeout(r.Context(), 3*time.Second)
		defer cancel()
		if err := db.PingContext(ctx); err != nil {
			httpx.WriteJSON(w, http.StatusServiceUnavailable, healthResponse{Status: "not_ready", Service: "tinywallet-server", Version: serviceVersion, Environment: cfg.Environment, Database: "down"})
			return
		}
		httpx.WriteJSON(w, http.StatusOK, healthResponse{Status: "ready", Service: "tinywallet-server", Version: serviceVersion, Environment: cfg.Environment, Database: "up"})
	})
	mux.HandleFunc("POST /api/v1/rpc/ethereum/sepolia", httpx.Adapt(rpcHandler.Proxy))
	mux.HandleFunc("POST /api/v1/transactions", httpx.Adapt(transactionHandler.Create))
	mux.HandleFunc("GET /api/v1/transactions", httpx.Adapt(transactionHandler.List))
	mux.HandleFunc("GET /api/v1/transactions/{transactionHash}", httpx.Adapt(transactionHandler.Get))
	mux.HandleFunc("GET /api/v1/assets/native", httpx.Adapt(assetHandler.Native))
	mux.HandleFunc("/", func(w http.ResponseWriter, _ *http.Request) {
		httpx.WriteJSON(w, http.StatusNotFound, &httpx.APIError{Status: http.StatusNotFound, Code: "NOT_FOUND", Message: "Resource not found"})
	})
	return httpx.Middleware(mux)
}
