package transaction

import (
	"context"
	"errors"
	"math/big"
	"time"

	"github.com/google/uuid"
)

type Status string

const (
	StatusPending   Status = "PENDING"
	StatusConfirmed Status = "CONFIRMED"
	StatusFailed    Status = "FAILED"
)

var ErrConflict = errors.New("transaction hash already exists with different data")

type WalletTransaction struct {
	ID                uuid.UUID
	ChainID           int64
	TransactionHash   string
	FromAddress       string
	ToAddress         string
	ValueWei          *big.Int
	Nonce             *big.Int
	Status            Status
	BlockNumber       *big.Int
	GasUsed           *big.Int
	EffectiveGasPrice *big.Int
	SubmittedAt       time.Time
	UpdatedAt         time.Time
}

type NewPendingTransaction struct {
	ChainID         int64
	TransactionHash string
	FromAddress     string
	ToAddress       string
	ValueWei        *big.Int
	Nonce           *big.Int
	SubmittedAt     time.Time
}

type Page struct {
	Items      []WalletTransaction
	Page       int
	PageSize   int
	TotalItems int64
}

type SaveResult struct {
	Transaction WalletTransaction
	Created     bool
}

type Repository interface {
	SavePending(context.Context, NewPendingTransaction) (SaveResult, error)
	Find(context.Context, int64, string) (*WalletTransaction, error)
	FindByAddress(context.Context, int64, string, *Status, int, int) (Page, error)
	FindPending(context.Context, int64, int) ([]WalletTransaction, error)
	MarkPendingChecked(context.Context, int64, string) error
	UpdateReceipt(context.Context, int64, string, bool, *big.Int, *big.Int, *big.Int) (*WalletTransaction, error)
}

type Receipt struct {
	Succeeded         bool
	BlockNumber       *big.Int
	GasUsed           *big.Int
	EffectiveGasPrice *big.Int
}

type ReceiptProvider interface {
	GetReceipt(context.Context, string) (*Receipt, error)
}
