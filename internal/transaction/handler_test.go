package transaction

import (
	"context"
	"math/big"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"

	"github.com/google/uuid"
)

type stubRepository struct {
	saved      *WalletTransaction
	saveResult SaveResult
	saveError  error
	pending    []WalletTransaction
	updated    []string
}

func (s *stubRepository) SavePending(_ context.Context, pending NewPendingTransaction) (SaveResult, error) {
	if s.saveError != nil {
		return SaveResult{}, s.saveError
	}
	if s.saveResult.Transaction.ID == uuid.Nil {
		s.saveResult = SaveResult{Created: true, Transaction: WalletTransaction{
			ID: uuid.New(), ChainID: pending.ChainID, TransactionHash: pending.TransactionHash,
			FromAddress: pending.FromAddress, ToAddress: pending.ToAddress, ValueWei: pending.ValueWei,
			Nonce: pending.Nonce, Status: StatusPending, SubmittedAt: pending.SubmittedAt, UpdatedAt: pending.SubmittedAt,
		}}
	}
	s.saved = &s.saveResult.Transaction
	return s.saveResult, nil
}
func (s *stubRepository) Find(context.Context, int64, string) (*WalletTransaction, error) {
	return s.saved, nil
}
func (s *stubRepository) FindByAddress(context.Context, int64, string, *Status, int, int) (Page, error) {
	return Page{}, nil
}
func (s *stubRepository) FindPending(context.Context, int64, int) ([]WalletTransaction, error) {
	return s.pending, nil
}
func (s *stubRepository) MarkPendingChecked(_ context.Context, _ int64, hash string) error {
	s.updated = append(s.updated, hash)
	return nil
}
func (s *stubRepository) UpdateReceipt(_ context.Context, _ int64, hash string, succeeded bool, blockNumber, gasUsed, effectiveGasPrice *big.Int) (*WalletTransaction, error) {
	s.updated = append(s.updated, hash)
	return nil, nil
}

func TestCreateTransaction(t *testing.T) {
	repository := &stubRepository{}
	handler := NewHandler(repository)
	handler.now = func() time.Time { return time.Date(2026, 9, 18, 10, 0, 0, 0, time.UTC) }
	body := `{"chainId":11155111,"transactionHash":"0xAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA","fromAddress":"0xBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB","toAddress":"0xCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCC","valueWei":"1","nonce":"0"}`
	request := httptest.NewRequest(http.MethodPost, "/api/v1/transactions", strings.NewReader(body))
	response := httptest.NewRecorder()
	if err := handler.Create(response, request); err != nil {
		t.Fatal(err)
	}
	if response.Code != http.StatusCreated {
		t.Fatalf("expected 201, got %d: %s", response.Code, response.Body.String())
	}
	if repository.saved.TransactionHash != strings.ToLower(repository.saved.TransactionHash) {
		t.Fatal("transaction hash was not normalized")
	}
}

func TestCreateRejectsNegativeValue(t *testing.T) {
	handler := NewHandler(&stubRepository{})
	body := `{"chainId":11155111,"transactionHash":"0xAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA","fromAddress":"0xBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB","toAddress":"0xCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCCC","valueWei":"-1","nonce":"0"}`
	err := handler.Create(httptest.NewRecorder(), httptest.NewRequest(http.MethodPost, "/", strings.NewReader(body)))
	if err == nil {
		t.Fatal("expected validation error")
	}
}

type stubReceiptProvider struct {
	receipts map[string]*Receipt
	errors   map[string]error
}

func (s stubReceiptProvider) GetReceipt(_ context.Context, hash string) (*Receipt, error) {
	return s.receipts[hash], s.errors[hash]
}

func TestSynchronizerIsolatesFailures(t *testing.T) {
	repository := &stubRepository{pending: []WalletTransaction{
		{ChainID: 1, TransactionHash: "confirmed"}, {ChainID: 1, TransactionHash: "pending"}, {ChainID: 1, TransactionHash: "error"},
	}}
	provider := stubReceiptProvider{
		receipts: map[string]*Receipt{"confirmed": {Succeeded: true, BlockNumber: big.NewInt(1), GasUsed: big.NewInt(2), EffectiveGasPrice: big.NewInt(3)}},
		errors:   map[string]error{"error": context.DeadlineExceeded},
	}
	result := NewSynchronizer(repository, provider, 1, 100).SyncOnce(context.Background())
	if result.Confirmed != 1 || result.StillPending != 1 || result.Errors != 1 || result.Inspected != 3 {
		t.Fatalf("unexpected sync result: %+v", result)
	}
}
