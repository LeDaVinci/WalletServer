package transaction_test

import (
	"context"
	"database/sql"
	"fmt"
	"math/big"
	"net/url"
	"os"
	"strings"
	"sync"
	"testing"
	"time"

	_ "github.com/jackc/pgx/v5/stdlib"

	"github.com/hang-wang/tinywallet-server/internal/config"
	"github.com/hang-wang/tinywallet-server/internal/database"
	"github.com/hang-wang/tinywallet-server/internal/transaction"
)

func TestPostgresRepositoryConcurrentIdempotency(t *testing.T) {
	rawURL := os.Getenv("TEST_DATABASE_URL")
	if rawURL == "" {
		t.Skip("TEST_DATABASE_URL is not set")
	}
	baseDB, err := sql.Open("pgx", rawURL)
	if err != nil {
		t.Fatal(err)
	}
	defer baseDB.Close()
	schema := fmt.Sprintf("tinywallet_test_%d", time.Now().UnixNano())
	if _, err := baseDB.Exec(`CREATE SCHEMA ` + schema); err != nil {
		t.Fatal(err)
	}
	defer baseDB.Exec(`DROP SCHEMA ` + schema + ` CASCADE`)
	testURL, err := url.Parse(rawURL)
	if err != nil {
		t.Fatal(err)
	}
	query := testURL.Query()
	query.Set("search_path", schema)
	testURL.RawQuery = query.Encode()
	db, err := database.Open(context.Background(), config.Config{
		DatabaseURL: testURL.String(), DatabaseUser: "tinywallet", DatabasePassword: "tinywallet",
		DatabaseMaxPoolSize: 10, DatabaseConnTimeout: 5 * time.Second,
	})
	if err != nil {
		t.Fatal(err)
	}
	defer db.Close()
	repository := transaction.NewPostgresRepository(db)
	pending := transaction.NewPendingTransaction{
		ChainID: 11_155_111, TransactionHash: "0x" + strings.Repeat("1", 64),
		FromAddress: "0x" + strings.Repeat("2", 40), ToAddress: "0x" + strings.Repeat("3", 40),
		ValueWei: big.NewInt(100), Nonce: big.NewInt(1), SubmittedAt: time.Now().UTC(),
	}
	const workers = 20
	var waitGroup sync.WaitGroup
	var mutex sync.Mutex
	created := 0
	errorsFound := make([]error, 0)
	for range workers {
		waitGroup.Add(1)
		go func() {
			defer waitGroup.Done()
			result, err := repository.SavePending(context.Background(), pending)
			mutex.Lock()
			defer mutex.Unlock()
			if err != nil {
				errorsFound = append(errorsFound, err)
			} else if result.Created {
				created++
			}
		}()
	}
	waitGroup.Wait()
	if len(errorsFound) > 0 || created != 1 {
		t.Fatalf("expected one insert and no errors, created=%d errors=%v", created, errorsFound)
	}
}
