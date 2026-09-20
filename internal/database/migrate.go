package database

import (
	"context"
	"crypto/sha256"
	"database/sql"
	"embed"
	"encoding/hex"
	"fmt"
	"io/fs"
	"regexp"
	"sort"
	"strconv"
)

//go:embed migrations/*.sql
var migrationFiles embed.FS

var migrationNamePattern = regexp.MustCompile(`^V([0-9]+)__([A-Za-z0-9_-]+)\.sql$`)

type migration struct {
	version  int64
	name     string
	checksum string
	sql      string
}

func migrate(ctx context.Context, db *sql.DB) error {
	connection, err := db.Conn(ctx)
	if err != nil {
		return fmt.Errorf("acquire migration connection: %w", err)
	}
	defer connection.Close()

	if _, err := connection.ExecContext(ctx, `SELECT pg_advisory_lock(784599211)`); err != nil {
		return fmt.Errorf("lock database migrations: %w", err)
	}
	defer connection.ExecContext(context.Background(), `SELECT pg_advisory_unlock(784599211)`)

	if _, err := connection.ExecContext(ctx, `
		CREATE TABLE IF NOT EXISTS schema_migrations (
			version BIGINT PRIMARY KEY,
			name TEXT NOT NULL,
			checksum VARCHAR(64) NOT NULL,
			applied_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
		)`); err != nil {
		return fmt.Errorf("create schema_migrations: %w", err)
	}

	migrations, err := loadMigrations()
	if err != nil {
		return err
	}
	for _, migration := range migrations {
		applied, err := migrationApplied(ctx, connection, migration)
		if err != nil {
			return err
		}
		if applied {
			continue
		}
		if err := importLegacyFlywayMigration(ctx, connection, migration); err != nil {
			return err
		}
		applied, err = migrationApplied(ctx, connection, migration)
		if err != nil || applied {
			if err != nil {
				return err
			}
			continue
		}
		if err := applyMigration(ctx, connection, migration); err != nil {
			return err
		}
	}
	return nil
}

func loadMigrations() ([]migration, error) {
	entries, err := fs.ReadDir(migrationFiles, "migrations")
	if err != nil {
		return nil, fmt.Errorf("read migrations: %w", err)
	}
	result := make([]migration, 0, len(entries))
	for _, entry := range entries {
		if entry.IsDir() {
			continue
		}
		matches := migrationNamePattern.FindStringSubmatch(entry.Name())
		if matches == nil {
			return nil, fmt.Errorf("invalid migration filename %q", entry.Name())
		}
		version, _ := strconv.ParseInt(matches[1], 10, 64)
		body, err := migrationFiles.ReadFile("migrations/" + entry.Name())
		if err != nil {
			return nil, fmt.Errorf("read migration %s: %w", entry.Name(), err)
		}
		hash := sha256.Sum256(body)
		result = append(result, migration{version: version, name: entry.Name(), checksum: hex.EncodeToString(hash[:]), sql: string(body)})
	}
	sort.Slice(result, func(i, j int) bool { return result[i].version < result[j].version })
	return result, nil
}

func migrationApplied(ctx context.Context, connection *sql.Conn, migration migration) (bool, error) {
	var checksum string
	err := connection.QueryRowContext(ctx, `SELECT checksum FROM schema_migrations WHERE version = $1`, migration.version).Scan(&checksum)
	if err == sql.ErrNoRows {
		return false, nil
	}
	if err != nil {
		return false, fmt.Errorf("read migration version %d: %w", migration.version, err)
	}
	if checksum != migration.checksum {
		return false, fmt.Errorf("migration V%d checksum changed", migration.version)
	}
	return true, nil
}

func importLegacyFlywayMigration(ctx context.Context, connection *sql.Conn, migration migration) error {
	var flywayExists bool
	if err := connection.QueryRowContext(ctx, `SELECT to_regclass('public.flyway_schema_history') IS NOT NULL`).Scan(&flywayExists); err != nil || !flywayExists {
		return err
	}
	var targetExists bool
	if err := connection.QueryRowContext(ctx, `SELECT to_regclass('transactions') IS NOT NULL`).Scan(&targetExists); err != nil || !targetExists {
		return err
	}
	var applied bool
	err := connection.QueryRowContext(ctx, `
		SELECT EXISTS (
			SELECT 1 FROM flyway_schema_history
			WHERE version = $1 AND success = TRUE
		)`, strconv.FormatInt(migration.version, 10)).Scan(&applied)
	if err != nil {
		return fmt.Errorf("inspect Flyway history: %w", err)
	}
	if applied {
		_, err = connection.ExecContext(ctx, `
			INSERT INTO schema_migrations(version, name, checksum)
			VALUES ($1, $2, $3)
			ON CONFLICT (version) DO NOTHING`, migration.version, migration.name, migration.checksum)
	}
	return err
}

func applyMigration(ctx context.Context, connection *sql.Conn, migration migration) error {
	tx, err := connection.BeginTx(ctx, nil)
	if err != nil {
		return fmt.Errorf("begin migration V%d: %w", migration.version, err)
	}
	defer tx.Rollback()
	if _, err := tx.ExecContext(ctx, migration.sql); err != nil {
		return fmt.Errorf("apply migration V%d: %w", migration.version, err)
	}
	if _, err := tx.ExecContext(ctx, `
		INSERT INTO schema_migrations(version, name, checksum)
		VALUES ($1, $2, $3)`, migration.version, migration.name, migration.checksum); err != nil {
		return fmt.Errorf("record migration V%d: %w", migration.version, err)
	}
	if err := tx.Commit(); err != nil {
		return fmt.Errorf("commit migration V%d: %w", migration.version, err)
	}
	return nil
}
