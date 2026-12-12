ALTER TABLE sessions
 ADD COLUMN session_id uuid NOT NULL DEFAULT gen_random_uuid() UNIQUE,
 ADD COLUMN issued_at timestamptz,
 ADD COLUMN revoked_at timestamptz,
 ADD COLUMN browser text NOT NULL DEFAULT '未知',
 ADD COLUMN platform text NOT NULL DEFAULT '未知';
UPDATE sessions SET issued_at=expires_at-interval '12 hours';
ALTER TABLE sessions ALTER issued_at SET DEFAULT clock_timestamp(), ALTER issued_at SET NOT NULL;
CREATE INDEX active_sessions ON sessions(account_id,expires_at) WHERE revoked_at IS NULL;
