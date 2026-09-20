package asset

import (
	"errors"
	"net/http"
	"strconv"

	"github.com/hang-wang/tinywallet-server/internal/httpx"
)

type Handler struct{ service *Service }

func NewHandler(service *Service) *Handler { return &Handler{service: service} }

func (h *Handler) Native(w http.ResponseWriter, r *http.Request) error {
	rawChainID := r.URL.Query().Get("chainId")
	chainID, err := strconv.ParseInt(rawChainID, 10, 64)
	if err != nil {
		return &httpx.APIError{Status: http.StatusBadRequest, Code: "INVALID_ASSET_QUERY", Message: "chainId is required"}
	}
	currency := r.URL.Query().Get("currency")
	if currency == "" {
		currency = "usd"
	}
	response, err := h.service.NativeAsset(r.Context(), chainID, currency)
	if err != nil {
		if errors.Is(err, ErrUpstream) {
			return &httpx.APIError{Status: http.StatusBadGateway, Code: "PRICE_UPSTREAM_UNAVAILABLE", Message: "Asset price is temporarily unavailable", Cause: err}
		}
		return &httpx.APIError{Status: http.StatusBadRequest, Code: "INVALID_ASSET_QUERY", Message: err.Error(), Cause: err}
	}
	httpx.WriteJSON(w, http.StatusOK, response)
	return nil
}
