package transaction

import (
	"context"
	"log/slog"
	"sync"
	"time"
)

type SyncConfig struct {
	Enabled   bool
	ChainID   int64
	Interval  time.Duration
	BatchSize int
}

type SyncResult struct {
	Inspected, Confirmed, Failed, StillPending, Errors int
}

type Synchronizer struct {
	repository      Repository
	receiptProvider ReceiptProvider
	chainID         int64
	batchSize       int
}

func NewSynchronizer(repository Repository, receiptProvider ReceiptProvider, chainID int64, batchSize int) *Synchronizer {
	return &Synchronizer{repository: repository, receiptProvider: receiptProvider, chainID: chainID, batchSize: batchSize}
}

func (s *Synchronizer) SyncOnce(ctx context.Context) (result SyncResult) {
	transactions, err := s.repository.FindPending(ctx, s.chainID, s.batchSize)
	if err != nil {
		result.Errors++
		slog.Warn("pending transaction query failed", "error", err)
		return result
	}
	result.Inspected = len(transactions)
	for _, pending := range transactions {
		if ctx.Err() != nil {
			return result
		}
		receipt, err := s.receiptProvider.GetReceipt(ctx, pending.TransactionHash)
		if err != nil {
			result.Errors++
			slog.Warn("pending transaction sync failed", "hash", redactedHash(pending.TransactionHash), "error", err)
		} else if receipt == nil {
			result.StillPending++
		} else {
			_, updateErr := s.repository.UpdateReceipt(ctx, pending.ChainID, pending.TransactionHash, receipt.Succeeded, receipt.BlockNumber, receipt.GasUsed, receipt.EffectiveGasPrice)
			if updateErr != nil {
				result.Errors++
				slog.Warn("pending transaction update failed", "hash", redactedHash(pending.TransactionHash), "error", updateErr)
			} else if receipt.Succeeded {
				result.Confirmed++
			} else {
				result.Failed++
			}
		}
		if err := s.repository.MarkPendingChecked(ctx, pending.ChainID, pending.TransactionHash); err != nil && ctx.Err() == nil {
			slog.Warn("pending transaction timestamp update failed", "hash", redactedHash(pending.TransactionHash), "error", err)
		}
	}
	return result
}

func StartSync(ctx context.Context, waitGroup *sync.WaitGroup, synchronizer *Synchronizer, config SyncConfig) {
	if !config.Enabled {
		slog.Info("pending transaction sync is disabled")
		return
	}
	waitGroup.Add(1)
	go func() {
		defer waitGroup.Done()
		run := func() {
			result := synchronizer.SyncOnce(ctx)
			if result.Inspected > 0 || result.Errors > 0 {
				slog.Info("pending transaction sync completed", "inspected", result.Inspected, "confirmed", result.Confirmed, "failed", result.Failed, "pending", result.StillPending, "errors", result.Errors)
			}
		}
		run()
		ticker := time.NewTicker(config.Interval)
		defer ticker.Stop()
		for {
			select {
			case <-ctx.Done():
				return
			case <-ticker.C:
				run()
			}
		}
	}()
	slog.Info("pending transaction sync started", "chainId", config.ChainID, "interval", config.Interval, "batchSize", config.BatchSize)
}

func redactedHash(hash string) string {
	if len(hash) <= 14 {
		return hash
	}
	return hash[:8] + "…" + hash[len(hash)-6:]
}
