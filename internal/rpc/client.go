package rpc

import (
	"bytes"
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"log/slog"
	"net"
	"net/http"
	"reflect"
	"time"
)

type UpstreamErrorKind string

const (
	UpstreamTimeout         UpstreamErrorKind = "timeout"
	UpstreamUnavailable     UpstreamErrorKind = "unavailable"
	UpstreamHTTP            UpstreamErrorKind = "http"
	UpstreamInvalidResponse UpstreamErrorKind = "invalid_response"
)

type UpstreamError struct {
	Kind       UpstreamErrorKind
	StatusCode int
	Cause      error
}

func (e *UpstreamError) Error() string { return fmt.Sprintf("RPC upstream %s", e.Kind) }
func (e *UpstreamError) Unwrap() error { return e.Cause }

type Request struct {
	JSONRPC string            `json:"jsonrpc"`
	Method  string            `json:"method"`
	Params  []json.RawMessage `json:"params"`
	ID      json.RawMessage   `json:"id"`
}

type Response map[string]json.RawMessage

type Client struct {
	url        string
	httpClient *http.Client
}

func NewClient(url string, timeout time.Duration) *Client {
	transport := http.DefaultTransport.(*http.Transport).Clone()
	transport.DialContext = (&net.Dialer{Timeout: min(timeout, 5*time.Second), KeepAlive: 30 * time.Second}).DialContext
	transport.ResponseHeaderTimeout = timeout
	return &Client{
		url:        url,
		httpClient: &http.Client{Transport: transport, Timeout: timeout},
	}
}

func (c *Client) Close() {
	c.httpClient.CloseIdleConnections()
}

func (c *Client) Call(ctx context.Context, request Request) (Response, error) {
	startedAt := time.Now()
	defer func() {
		slog.Info("Ethereum RPC", "method", request.Method, "durationMs", time.Since(startedAt).Milliseconds())
	}()
	body, err := json.Marshal(request)
	if err != nil {
		return nil, err
	}
	httpRequest, err := http.NewRequestWithContext(ctx, http.MethodPost, c.url, bytes.NewReader(body))
	if err != nil {
		return nil, err
	}
	httpRequest.Header.Set("Content-Type", "application/json")
	response, err := c.httpClient.Do(httpRequest)
	if err != nil {
		if errors.Is(err, context.DeadlineExceeded) || isTimeout(err) {
			return nil, &UpstreamError{Kind: UpstreamTimeout, Cause: err}
		}
		return nil, &UpstreamError{Kind: UpstreamUnavailable, Cause: err}
	}
	defer response.Body.Close()
	if response.StatusCode < 200 || response.StatusCode >= 300 {
		io.Copy(io.Discard, io.LimitReader(response.Body, 64<<10))
		return nil, &UpstreamError{Kind: UpstreamHTTP, StatusCode: response.StatusCode}
	}
	bodyBytes, err := io.ReadAll(io.LimitReader(response.Body, maxRPCResponseBytes+1))
	if err != nil || len(bodyBytes) > maxRPCResponseBytes {
		return nil, &UpstreamError{Kind: UpstreamInvalidResponse, Cause: errors.New("RPC response body is too large or unreadable")}
	}
	var rpcResponse Response
	decoder := json.NewDecoder(bytes.NewReader(bodyBytes))
	if err := decoder.Decode(&rpcResponse); err != nil {
		return nil, &UpstreamError{Kind: UpstreamInvalidResponse, Cause: err}
	}
	var extra any
	if err := decoder.Decode(&extra); err != io.EOF {
		return nil, &UpstreamError{Kind: UpstreamInvalidResponse, Cause: errors.New("RPC response contains trailing data")}
	}
	if !validResponse(rpcResponse, request.ID) {
		return nil, &UpstreamError{Kind: UpstreamInvalidResponse, Cause: errors.New("invalid JSON-RPC response envelope")}
	}
	return rpcResponse, nil
}

func validResponse(response Response, requestID json.RawMessage) bool {
	var version string
	if err := json.Unmarshal(response["jsonrpc"], &version); err != nil || version != "2.0" {
		return false
	}
	if !jsonEqual(response["id"], requestID) {
		return false
	}
	_, hasResult := response["result"]
	errorValue, hasError := response["error"]
	if hasResult == hasError {
		return false
	}
	if !hasError {
		return true
	}
	var rpcError map[string]json.RawMessage
	if err := json.Unmarshal(errorValue, &rpcError); err != nil {
		return false
	}
	var message string
	if err := json.Unmarshal(rpcError["message"], &message); err != nil {
		return false
	}
	decoder := json.NewDecoder(bytes.NewReader(rpcError["code"]))
	decoder.UseNumber()
	var code json.Number
	if err := decoder.Decode(&code); err != nil {
		return false
	}
	_, err := code.Int64()
	return err == nil
}

func jsonEqual(left, right json.RawMessage) bool {
	var leftValue, rightValue any
	leftDecoder := json.NewDecoder(bytes.NewReader(left))
	leftDecoder.UseNumber()
	rightDecoder := json.NewDecoder(bytes.NewReader(right))
	rightDecoder.UseNumber()
	return leftDecoder.Decode(&leftValue) == nil && rightDecoder.Decode(&rightValue) == nil && reflect.DeepEqual(leftValue, rightValue)
}

func isTimeout(err error) bool {
	var networkError net.Error
	return errors.As(err, &networkError) && networkError.Timeout()
}

const maxRPCResponseBytes = 2 << 20
