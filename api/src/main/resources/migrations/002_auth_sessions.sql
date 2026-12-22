DO $migration$
BEGIN
SET LOCAL search_path = public, pg_catalog;
PERFORM pg_advisory_xact_lock(209151998);
ALTER TABLE users ADD COLUMN IF NOT EXISTS account_id uuid NOT NULL DEFAULT gen_random_uuid();
CREATE UNIQUE INDEX IF NOT EXISTS users_account_id_idx ON users (account_id);

CREATE TABLE IF NOT EXISTS auth_sessions (
    id uuid PRIMARY KEY,
    account_id uuid NOT NULL REFERENCES users (account_id) ON DELETE CASCADE,
    created_at timestamptz NOT NULL,
    expires_at timestamptz NOT NULL,
    revoked_at timestamptz
);
CREATE INDEX IF NOT EXISTS auth_sessions_account_id_idx ON auth_sessions (account_id);
CREATE INDEX IF NOT EXISTS auth_sessions_expires_at_idx ON auth_sessions (expires_at);

CREATE TABLE IF NOT EXISTS auth_refresh_tokens (
    digest varchar(64) PRIMARY KEY,
    session_id uuid NOT NULL REFERENCES auth_sessions (id) ON DELETE CASCADE,
    consumed_at timestamptz
);
CREATE INDEX IF NOT EXISTS auth_refresh_tokens_session_id_idx ON auth_refresh_tokens (session_id);
END;
$migration$;
