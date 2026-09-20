package rpc

import (
	"context"
	"encoding/json"
	"errors"
	"net/http"
	"net/http/httptest"
	"testing"
	"time"
)

func TestValidateRequest(t *testing.T) {
	valid := Request{JSONRPC: "2.0", Method: "eth_getBalance", Params: []json.RawMessage{json.RawMessage(`"0x1111111111111111111111111111111111111111"`), json.RawMessage(`"latest"`)}, ID: json.RawMessage(`1`)}
	if err := validateRequest(valid); err != nil {
		t.Fatalf("valid request rejected: %v", err)
	}
	invalid := valid
	invalid.Method = "debug_traceTransaction"
	if err := validateRequest(invalid); err == nil {
		t.Fatal("disallowed method accepted")
	}
}

func TestClientValidatesResponseEnvelope(t *testing.T) {
	upstream := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "application/json")
		w.Write([]byte(`{"jsonrpc":"2.0","id":1,"result":"0x1"}`))
	}))
	defer upstream.Close()
	client := NewClient(upstream.URL, time.Second)
	defer client.Close()
	response, err := client.Call(context.Background(), Request{JSONRPC: "2.0", Method: "eth_chainId", Params: []json.RawMessage{}, ID: json.RawMessage(`1`)})
	if err != nil {
		t.Fatal(err)
	}
	if string(response["result"]) != `"0x1"` {
		t.Fatalf("unexpected result: %s", response["result"])
	}
}

func TestClientRejectsMismatchedID(t *testing.T) {
	upstream := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Write([]byte(`{"jsonrpc":"2.0","id":2,"result":"0x1"}`))
	}))
	defer upstream.Close()
	client := NewClient(upstream.URL, time.Second)
	defer client.Close()
	_, err := client.Call(context.Background(), Request{JSONRPC: "2.0", Method: "eth_chainId", Params: []json.RawMessage{}, ID: json.RawMessage(`1`)})
	var upstreamError *UpstreamError
	if !errors.As(err, &upstreamError) || upstreamError.Kind != UpstreamInvalidResponse {
		t.Fatalf("expected invalid response, got %v", err)
	}
}
