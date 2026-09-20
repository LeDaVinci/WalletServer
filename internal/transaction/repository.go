package transaction

import (
	"context"
	"database/sql"
	"fmt"
	"math/big"
	"time"

	"github.com/google/uuid"
)

type PostgresRepository struct {
	db *sql.DB
}

func NewPostgresRepository(db *sql.DB) *PostgresRepository {
	return &PostgresRepository{db: db}
}

func (r *PostgresRepository) SavePending(ctx context.Context, pending NewPendingTransaction) (SaveResult, error) {
	tx, err := r.db.BeginTx(ctx, nil)
	if err != nil {
		return SaveResult{}, fmt.Errorf("begin save transaction: %w", err)
	}
	defer tx.Rollback()

	id := uuid.New()
	result, err := tx.ExecContext(ctx, `
		INSERT INTO transactions (
			id, chain_id, transaction_hash, from_address, to_address,
			value_wei, nonce, status, submitted_at, updated_at
		) VALUES ($1, $2, $3, $4, $5, $6, $7, 'PENDING', $8, $8)
		ON CONFLICT (chain_id, transaction_hash) DO NOTHING`,
		id, pending.ChainID, pending.TransactionHash, pending.FromAddress, pending.ToAddress,
		pending.ValueWei.String(), pending.Nonce.String(), pending.SubmittedAt.UTC(),
	)
	if err != nil {
		return SaveResult{}, fmt.Errorf("insert transaction: %w", err)
	}
	rowsAffected, err := result.RowsAffected()
	if err != nil {
		return SaveResult{}, fmt.Errorf("read inserted row count: %w", err)
	}
	stored, err := findWith(ctx, tx, pending.ChainID, pending.TransactionHash)
	if err != nil {
		return SaveResult{}, err
	}
	if stored == nil {
		return SaveResult{}, fmt.Errorf("insert completed without a readable row")
	}
	if rowsAffected == 0 && !matches(*stored, pending) {
		return SaveResult{}, ErrConflict
	}
	if err := tx.Commit(); err != nil {
		return SaveResult{}, fmt.Errorf("commit save transaction: %w", err)
	}
	return SaveResult{Transaction: *stored, Created: rowsAffected > 0}, nil
}

func (r *PostgresRepository) Find(ctx context.Context, chainID int64, hash string) (*WalletTransaction, error) {
	return findWith(ctx, r.db, chainID, hash)
}

func (r *PostgresRepository) FindByAddress(ctx context.Context, chainID int64, address string, status *Status, page, pageSize int) (Page, error) {
	tx, err := r.db.BeginTx(ctx, &sql.TxOptions{ReadOnly: true, Isolation: sql.LevelRepeatableRead})
	if err != nil {
		return Page{}, fmt.Errorf("begin list transactions: %w", err)
	}
	defer tx.Rollback()

	condition := `chain_id = $1 AND (from_address = $2 OR to_address = $2)`
	args := []any{chainID, address}
	if status != nil {
		condition += ` AND status = $3`
		args = append(args, string(*status))
	}
	var total int64
	if err := tx.QueryRowContext(ctx, `SELECT COUNT(*) FROM transactions WHERE `+condition, args...).Scan(&total); err != nil {
		return Page{}, fmt.Errorf("count transactions: %w", err)
	}
	queryArgs := append(append([]any{}, args...), pageSize, int64(page-1)*int64(pageSize))
	limitPlaceholder := len(args) + 1
	offsetPlaceholder := len(args) + 2
	rows, err := tx.QueryContext(ctx, fmt.Sprintf(`
		SELECT %s FROM transactions
		WHERE %s
		ORDER BY submitted_at DESC, id DESC
		LIMIT $%d OFFSET $%d`, transactionColumns, condition, limitPlaceholder, offsetPlaceholder), queryArgs...)
	if err != nil {
		return Page{}, fmt.Errorf("list transactions: %w", err)
	}
	defer rows.Close()
	items := make([]WalletTransaction, 0, pageSize)
	for rows.Next() {
		item, err := scanTransaction(rows)
		if err != nil {
			return Page{}, err
		}
		items = append(items, *item)
	}
	if err := rows.Err(); err != nil {
		return Page{}, fmt.Errorf("iterate transactions: %w", err)
	}
	if err := tx.Commit(); err != nil {
		return Page{}, fmt.Errorf("commit list transactions: %w", err)
	}
	return Page{Items: items, Page: page, PageSize: pageSize, TotalItems: total}, nil
}

func (r *PostgresRepository) FindPending(ctx context.Context, chainID int64, limit int) ([]WalletTransaction, error) {
	rows, err := r.db.QueryContext(ctx, fmt.Sprintf(`
		SELECT %s FROM transactions
		WHERE chain_id = $1 AND status = 'PENDING'
		ORDER BY updated_at ASC
		LIMIT $2`, transactionColumns), chainID, limit)
	if err != nil {
		return nil, fmt.Errorf("find pending transactions: %w", err)
	}
	defer rows.Close()
	result := make([]WalletTransaction, 0, limit)
	for rows.Next() {
		item, err := scanTransaction(rows)
		if err != nil {
			return nil, err
		}
		result = append(result, *item)
	}
	return result, rows.Err()
}

func (r *PostgresRepository) MarkPendingChecked(ctx context.Context, chainID int64, hash string) error {
	_, err := r.db.ExecContext(ctx, `
		UPDATE transactions SET updated_at = $3
		WHERE chain_id = $1 AND transaction_hash = $2 AND status = 'PENDING'`,
		chainID, hash, time.Now().UTC())
	if err != nil {
		return fmt.Errorf("mark pending checked: %w", err)
	}
	return nil
}

func (r *PostgresRepository) UpdateReceipt(ctx context.Context, chainID int64, hash string, succeeded bool, blockNumber, gasUsed, effectiveGasPrice *big.Int) (*WalletTransaction, error) {
	status := StatusFailed
	if succeeded {
		status = StatusConfirmed
	}
	_, err := r.db.ExecContext(ctx, `
		UPDATE transactions SET
			status = $3, block_number = $4, gas_used = $5,
			effective_gas_price = $6, updated_at = $7
		WHERE chain_id = $1 AND transaction_hash = $2 AND status = 'PENDING'`,
		chainID, hash, status, blockNumber.String(), gasUsed.String(), effectiveGasPrice.String(), time.Now().UTC())
	if err != nil {
		return nil, fmt.Errorf("update transaction receipt: %w", err)
	}
	return r.Find(ctx, chainID, hash)
}

const transactionColumns = `
	id, chain_id, transaction_hash, from_address, to_address,
	value_wei::text, nonce::text, status,
	block_number::text, gas_used::text, effective_gas_price::text,
	submitted_at, updated_at`

type queryRower interface {
	QueryRowContext(context.Context, string, ...any) *sql.Row
}

func findWith(ctx context.Context, db queryRower, chainID int64, hash string) (*WalletTransaction, error) {
	row := db.QueryRowContext(ctx, fmt.Sprintf(`SELECT %s FROM transactions WHERE chain_id = $1 AND transaction_hash = $2 LIMIT 1`, transactionColumns), chainID, hash)
	result, err := scanTransaction(row)
	if err == sql.ErrNoRows {
		return nil, nil
	}
	if err != nil {
		return nil, err
	}
	return result, nil
}

type scanner interface {
	Scan(...any) error
}

func scanTransaction(row scanner) (*WalletTransaction, error) {
	var result WalletTransaction
	var valueWei, nonce string
	var blockNumber, gasUsed, effectiveGasPrice sql.NullString
	if err := row.Scan(
		&result.ID, &result.ChainID, &result.TransactionHash, &result.FromAddress, &result.ToAddress,
		&valueWei, &nonce, &result.Status,
		&blockNumber, &gasUsed, &effectiveGasPrice,
		&result.SubmittedAt, &result.UpdatedAt,
	); err != nil {
		return nil, err
	}
	var ok bool
	if result.ValueWei, ok = new(big.Int).SetString(valueWei, 10); !ok {
		return nil, fmt.Errorf("invalid value_wei %q", valueWei)
	}
	if result.Nonce, ok = new(big.Int).SetString(nonce, 10); !ok {
		return nil, fmt.Errorf("invalid nonce %q", nonce)
	}
	var err error
	if result.BlockNumber, err = nullableBigInt(blockNumber); err != nil {
		return nil, err
	}
	if result.GasUsed, err = nullableBigInt(gasUsed); err != nil {
		return nil, err
	}
	if result.EffectiveGasPrice, err = nullableBigInt(effectiveGasPrice); err != nil {
		return nil, err
	}
	return &result, nil
}

func nullableBigInt(value sql.NullString) (*big.Int, error) {
	if !value.Valid {
		return nil, nil
	}
	result, ok := new(big.Int).SetString(value.String, 10)
	if !ok {
		return nil, fmt.Errorf("invalid numeric value %q", value.String)
	}
	return result, nil
}

func matches(stored WalletTransaction, pending NewPendingTransaction) bool {
	return stored.ChainID == pending.ChainID &&
		stored.TransactionHash == pending.TransactionHash &&
		stored.FromAddress == pending.FromAddress &&
		stored.ToAddress == pending.ToAddress &&
		stored.ValueWei.Cmp(pending.ValueWei) == 0 &&
		stored.Nonce.Cmp(pending.Nonce) == 0
}
