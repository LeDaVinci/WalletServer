package transaction

import (
	"errors"
	"math/big"
	"net/http"
	"regexp"
	"strconv"
	"strings"
	"time"

	"github.com/hang-wang/tinywallet-server/internal/httpx"
)

const maxTransactionRequestBodyBytes = 16 * 1024

var (
	addressPattern = regexp.MustCompile(`^0x[0-9a-fA-F]{40}$`)
	hashPattern    = regexp.MustCompile(`^0x[0-9a-fA-F]{64}$`)
	decimalPattern = regexp.MustCompile(`^(0|[1-9][0-9]*)$`)
)

type Handler struct {
	repository Repository
	now        func() time.Time
}

func NewHandler(repository Repository) *Handler {
	return &Handler{repository: repository, now: time.Now}
}

type createRequest struct {
	ChainID         int64  `json:"chainId"`
	TransactionHash string `json:"transactionHash"`
	FromAddress     string `json:"fromAddress"`
	ToAddress       string `json:"toAddress"`
	ValueWei        string `json:"valueWei"`
	Nonce           string `json:"nonce"`
}

type response struct {
	ID                string  `json:"id"`
	ChainID           int64   `json:"chainId"`
	TransactionHash   string  `json:"transactionHash"`
	FromAddress       string  `json:"fromAddress"`
	ToAddress         string  `json:"toAddress"`
	ValueWei          string  `json:"valueWei"`
	Nonce             string  `json:"nonce"`
	Status            string  `json:"status"`
	BlockNumber       *string `json:"blockNumber,omitempty"`
	GasUsed           *string `json:"gasUsed,omitempty"`
	EffectiveGasPrice *string `json:"effectiveGasPrice,omitempty"`
	SubmittedAt       string  `json:"submittedAt"`
	UpdatedAt         string  `json:"updatedAt"`
}

type pageResponse struct {
	Items      []response `json:"items"`
	Page       int        `json:"page"`
	PageSize   int        `json:"pageSize"`
	TotalItems int64      `json:"totalItems"`
	TotalPages int64      `json:"totalPages"`
}

func (h *Handler) Create(w http.ResponseWriter, r *http.Request) error {
	var request createRequest
	if err := httpx.DecodeJSON(w, r, &request, maxTransactionRequestBodyBytes); err != nil {
		return err
	}
	pending, err := h.validateCreate(request)
	if err != nil {
		return err
	}
	result, err := h.repository.SavePending(r.Context(), pending)
	if errors.Is(err, ErrConflict) {
		return &httpx.APIError{Status: http.StatusConflict, Code: "TRANSACTION_CONFLICT", Message: "Transaction hash already exists with different data", Cause: err}
	}
	if err != nil {
		return err
	}
	status := http.StatusOK
	if result.Created {
		status = http.StatusCreated
	}
	httpx.WriteJSON(w, status, toResponse(result.Transaction))
	return nil
}

func (h *Handler) List(w http.ResponseWriter, r *http.Request) error {
	chainID, err := requiredPositiveInt64(r.URL.Query().Get("chainId"), "chainId")
	if err != nil {
		return err
	}
	address := r.URL.Query().Get("address")
	if !addressPattern.MatchString(address) {
		return invalidQuery("address is invalid")
	}
	address = strings.ToLower(address)
	status, err := parseStatus(r.URL.Query().Get("status"))
	if err != nil {
		return err
	}
	page, err := positiveIntOrDefault(r.URL.Query().Get("page"), 1, "page")
	if err != nil {
		return err
	}
	pageSize, err := positiveIntOrDefault(r.URL.Query().Get("pageSize"), 20, "pageSize")
	if err != nil {
		return err
	}
	if pageSize > 100 {
		return invalidQuery("pageSize must be between 1 and 100")
	}
	result, err := h.repository.FindByAddress(r.Context(), chainID, address, status, page, pageSize)
	if err != nil {
		return err
	}
	items := make([]response, len(result.Items))
	for i, transaction := range result.Items {
		items[i] = toResponse(transaction)
	}
	totalPages := int64(0)
	if result.TotalItems > 0 {
		totalPages = (result.TotalItems + int64(pageSize) - 1) / int64(pageSize)
	}
	httpx.WriteJSON(w, http.StatusOK, pageResponse{Items: items, Page: page, PageSize: pageSize, TotalItems: result.TotalItems, TotalPages: totalPages})
	return nil
}

func (h *Handler) Get(w http.ResponseWriter, r *http.Request) error {
	chainID, err := requiredPositiveInt64(r.URL.Query().Get("chainId"), "chainId")
	if err != nil {
		return err
	}
	hash := r.PathValue("transactionHash")
	if !hashPattern.MatchString(hash) {
		return invalidQuery("transactionHash is invalid")
	}
	transaction, err := h.repository.Find(r.Context(), chainID, strings.ToLower(hash))
	if err != nil {
		return err
	}
	if transaction == nil {
		return &httpx.APIError{Status: http.StatusNotFound, Code: "TRANSACTION_NOT_FOUND", Message: "Transaction not found"}
	}
	httpx.WriteJSON(w, http.StatusOK, toResponse(*transaction))
	return nil
}

func (h *Handler) validateCreate(request createRequest) (NewPendingTransaction, error) {
	if request.ChainID <= 0 {
		return NewPendingTransaction{}, invalidTransaction("chainId must be positive")
	}
	if !hashPattern.MatchString(request.TransactionHash) {
		return NewPendingTransaction{}, invalidTransaction("transactionHash is invalid")
	}
	if !addressPattern.MatchString(request.FromAddress) {
		return NewPendingTransaction{}, invalidTransaction("fromAddress is invalid")
	}
	if !addressPattern.MatchString(request.ToAddress) {
		return NewPendingTransaction{}, invalidTransaction("toAddress is invalid")
	}
	valueWei := parseEthereumQuantity(request.ValueWei)
	if valueWei == nil {
		return NewPendingTransaction{}, invalidTransaction("valueWei must be a non-negative decimal integer with at most 78 digits")
	}
	nonce := parseEthereumQuantity(request.Nonce)
	if nonce == nil {
		return NewPendingTransaction{}, invalidTransaction("nonce must be a non-negative decimal integer with at most 78 digits")
	}
	return NewPendingTransaction{
		ChainID: request.ChainID, TransactionHash: strings.ToLower(request.TransactionHash),
		FromAddress: strings.ToLower(request.FromAddress), ToAddress: strings.ToLower(request.ToAddress),
		ValueWei: valueWei, Nonce: nonce, SubmittedAt: h.now().UTC(),
	}, nil
}

func parseEthereumQuantity(value string) *big.Int {
	if len(value) > 78 || !decimalPattern.MatchString(value) {
		return nil
	}
	result, ok := new(big.Int).SetString(value, 10)
	if !ok {
		return nil
	}
	return result
}

func parseStatus(raw string) (*Status, error) {
	if raw == "" {
		return nil, nil
	}
	status := Status(strings.ToUpper(raw))
	if status != StatusPending && status != StatusConfirmed && status != StatusFailed {
		return nil, invalidQuery("status must be PENDING, CONFIRMED, or FAILED")
	}
	return &status, nil
}

func requiredPositiveInt64(raw, name string) (int64, error) {
	value, err := strconv.ParseInt(raw, 10, 64)
	if err != nil || value <= 0 {
		return 0, invalidQuery(name + " must be a positive integer")
	}
	return value, nil
}

func positiveIntOrDefault(raw string, fallback int, name string) (int, error) {
	if raw == "" {
		return fallback, nil
	}
	value, err := strconv.Atoi(raw)
	if err != nil || value <= 0 {
		return 0, invalidQuery(name + " must be a positive integer")
	}
	return value, nil
}

func invalidTransaction(message string) error {
	return &httpx.APIError{Status: http.StatusBadRequest, Code: "INVALID_TRANSACTION", Message: message}
}

func invalidQuery(message string) error {
	return &httpx.APIError{Status: http.StatusBadRequest, Code: "INVALID_QUERY", Message: message}
}

func toResponse(transaction WalletTransaction) response {
	return response{
		ID: transaction.ID.String(), ChainID: transaction.ChainID, TransactionHash: transaction.TransactionHash,
		FromAddress: transaction.FromAddress, ToAddress: transaction.ToAddress,
		ValueWei: transaction.ValueWei.String(), Nonce: transaction.Nonce.String(), Status: string(transaction.Status),
		BlockNumber: stringPointer(transaction.BlockNumber), GasUsed: stringPointer(transaction.GasUsed),
		EffectiveGasPrice: stringPointer(transaction.EffectiveGasPrice),
		SubmittedAt:       transaction.SubmittedAt.UTC().Format(time.RFC3339Nano), UpdatedAt: transaction.UpdatedAt.UTC().Format(time.RFC3339Nano),
	}
}

func stringPointer(value *big.Int) *string {
	if value == nil {
		return nil
	}
	result := value.String()
	return &result
}
