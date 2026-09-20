package rpc

import (
	"bytes"
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"math/big"

	"github.com/hang-wang/tinywallet-server/internal/transaction"
)

type ReceiptProvider struct{ client *Client }

func NewReceiptProvider(client *Client) *ReceiptProvider { return &ReceiptProvider{client: client} }

func (p *ReceiptProvider) GetReceipt(ctx context.Context, transactionHash string) (*transaction.Receipt, error) {
	request := Request{
		JSONRPC: "2.0", Method: "eth_getTransactionReceipt",
		Params: []json.RawMessage{json.RawMessage(fmt.Sprintf("%q", transactionHash))},
		ID:     json.RawMessage(`"pending-transaction-sync"`),
	}
	response, err := p.client.Call(ctx, request)
	if err != nil {
		return nil, err
	}
	if rpcError, exists := response["error"]; exists {
		return nil, fmt.Errorf("Ethereum RPC returned an error: %s", rpcError)
	}
	result, exists := response["result"]
	if !exists {
		return nil, errors.New("Ethereum RPC response has no result")
	}
	if bytes.Equal(bytes.TrimSpace(result), []byte("null")) {
		return nil, nil
	}
	var receipt map[string]json.RawMessage
	if json.Unmarshal(result, &receipt) != nil {
		return nil, errors.New("transaction receipt is not an object")
	}
	status, err := requiredHexQuantity(receipt, "status")
	if err != nil || (status.Sign() != 0 && status.Cmp(big.NewInt(1)) != 0) {
		return nil, errors.New("transaction receipt has an invalid status")
	}
	blockNumber, err := requiredHexQuantity(receipt, "blockNumber")
	if err != nil {
		return nil, err
	}
	gasUsed, err := requiredHexQuantity(receipt, "gasUsed")
	if err != nil {
		return nil, err
	}
	effectiveGasPrice, err := requiredHexQuantity(receipt, "effectiveGasPrice")
	if err != nil {
		return nil, err
	}
	return &transaction.Receipt{
		Succeeded: status.Cmp(big.NewInt(1)) == 0, BlockNumber: blockNumber,
		GasUsed: gasUsed, EffectiveGasPrice: effectiveGasPrice,
	}, nil
}

func requiredHexQuantity(object map[string]json.RawMessage, name string) (*big.Int, error) {
	raw := rawString(object[name])
	if !hexQuantityPattern.MatchString(raw) {
		return nil, fmt.Errorf("transaction receipt has an invalid %s", name)
	}
	value, ok := new(big.Int).SetString(raw[2:], 16)
	if !ok {
		return nil, fmt.Errorf("transaction receipt has an invalid %s", name)
	}
	return value, nil
}
