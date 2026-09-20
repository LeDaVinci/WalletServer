package rpc

import (
	"bytes"
	"encoding/json"
	"errors"
	"net/http"
	"regexp"

	"github.com/hang-wang/tinywallet-server/internal/httpx"
)

const maxRPCRequestBodyBytes = 128 * 1024

var (
	addressPattern        = regexp.MustCompile(`^0x[0-9a-fA-F]{40}$`)
	hashPattern           = regexp.MustCompile(`^0x[0-9a-fA-F]{64}$`)
	hexQuantityPattern    = regexp.MustCompile(`^0x(0|[1-9a-fA-F][0-9a-fA-F]*)$`)
	rawTransactionPattern = regexp.MustCompile(`^0x([0-9a-fA-F]{2})+$`)
	allowedMethods        = map[string]bool{
		"eth_chainId": true, "eth_estimateGas": true, "eth_getBalance": true,
		"eth_getBlockByNumber": true, "eth_getTransactionCount": true,
		"eth_getTransactionReceipt": true, "eth_maxPriorityFeePerGas": true,
		"eth_sendRawTransaction": true,
	}
)

type Handler struct{ client *Client }

func NewHandler(client *Client) *Handler { return &Handler{client: client} }

func (h *Handler) Proxy(w http.ResponseWriter, r *http.Request) error {
	var request Request
	if err := httpx.DecodeJSON(w, r, &request, maxRPCRequestBodyBytes); err != nil {
		return err
	}
	if err := validateRequest(request); err != nil {
		return err
	}
	response, err := h.client.Call(r.Context(), request)
	if err != nil {
		return mapUpstreamError(err)
	}
	httpx.WriteJSON(w, http.StatusOK, response)
	return nil
}

func validateRequest(request Request) error {
	if request.JSONRPC != "2.0" {
		return &httpx.APIError{Status: http.StatusBadRequest, Code: "INVALID_JSON_RPC_VERSION", Message: "jsonrpc must be 2.0"}
	}
	if !allowedMethods[request.Method] {
		return &httpx.APIError{Status: http.StatusForbidden, Code: "RPC_METHOD_NOT_ALLOWED", Message: "Ethereum RPC method is not allowed"}
	}
	if !validID(request.ID) || !validParams(request.Method, request.Params) {
		return &httpx.APIError{Status: http.StatusBadRequest, Code: "INVALID_RPC_PARAMS", Message: "Ethereum RPC request parameters are invalid"}
	}
	return nil
}

func validID(raw json.RawMessage) bool {
	if len(raw) == 0 || bytes.Equal(bytes.TrimSpace(raw), []byte("null")) {
		return false
	}
	var text string
	if json.Unmarshal(raw, &text) == nil {
		return true
	}
	decoder := json.NewDecoder(bytes.NewReader(raw))
	decoder.UseNumber()
	var number json.Number
	if err := decoder.Decode(&number); err != nil {
		return false
	}
	_, err := number.Int64()
	return err == nil
}

func validParams(method string, params []json.RawMessage) bool {
	switch method {
	case "eth_chainId", "eth_maxPriorityFeePerGas":
		return len(params) == 0
	case "eth_getBalance":
		return addressAndTag(params, "latest")
	case "eth_getTransactionCount":
		return addressAndTag(params, "pending")
	case "eth_getBlockByNumber":
		return len(params) == 2 && rawString(params[0]) == "latest" && rawBool(params[1]) != nil && !*rawBool(params[1])
	case "eth_estimateGas":
		return validGasEstimate(params)
	case "eth_sendRawTransaction":
		return len(params) == 1 && rawTransactionPattern.MatchString(rawString(params[0]))
	case "eth_getTransactionReceipt":
		return len(params) == 1 && hashPattern.MatchString(rawString(params[0]))
	default:
		return false
	}
}

func addressAndTag(params []json.RawMessage, tag string) bool {
	return len(params) == 2 && addressPattern.MatchString(rawString(params[0])) && rawString(params[1]) == tag
}

func validGasEstimate(params []json.RawMessage) bool {
	if len(params) != 1 {
		return false
	}
	var transaction map[string]json.RawMessage
	if json.Unmarshal(params[0], &transaction) != nil || len(transaction) != 3 {
		return false
	}
	return addressPattern.MatchString(rawString(transaction["from"])) &&
		addressPattern.MatchString(rawString(transaction["to"])) &&
		hexQuantityPattern.MatchString(rawString(transaction["value"]))
}

func rawString(raw json.RawMessage) string {
	var value string
	if json.Unmarshal(raw, &value) != nil {
		return ""
	}
	return value
}

func rawBool(raw json.RawMessage) *bool {
	var value bool
	if json.Unmarshal(raw, &value) != nil {
		return nil
	}
	return &value
}

func mapUpstreamError(err error) error {
	var upstream *UpstreamError
	if !errors.As(err, &upstream) {
		return err
	}
	switch upstream.Kind {
	case UpstreamTimeout:
		return &httpx.APIError{Status: http.StatusGatewayTimeout, Code: "RPC_UPSTREAM_TIMEOUT", Message: "Ethereum RPC upstream timed out", Cause: err}
	case UpstreamUnavailable:
		return &httpx.APIError{Status: http.StatusBadGateway, Code: "RPC_UPSTREAM_UNAVAILABLE", Message: "Ethereum RPC upstream unavailable", Cause: err}
	case UpstreamHTTP:
		return &httpx.APIError{Status: http.StatusBadGateway, Code: "RPC_UPSTREAM_HTTP_ERROR", Message: "Ethereum RPC upstream returned an HTTP error", Cause: err}
	default:
		return &httpx.APIError{Status: http.StatusBadGateway, Code: "RPC_UPSTREAM_INVALID_RESPONSE", Message: "Ethereum RPC upstream returned an invalid response", Cause: err}
	}
}
