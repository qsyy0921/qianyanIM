DO $$ BEGIN
 IF EXISTS (SELECT 1 FROM accounts WHERE id !~ '^[a-z][a-z0-9_]{0,23}$') OR
    EXISTS (SELECT 1 FROM accounts GROUP BY lower(trim(id)) HAVING count(*)>1)
 THEN RAISE EXCEPTION 'account normalization conflict'; END IF;
END $$;
ALTER TABLE accounts ADD CHECK (id ~ '^[a-z][a-z0-9_]{0,23}$');
CREATE TABLE limit_subjects (
    scope text NOT NULL, subject text NOT NULL, touched timestamptz NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY(scope,subject)
);
CREATE TABLE limit_events (
    scope text NOT NULL, subject text NOT NULL, occurred timestamptz NOT NULL DEFAULT clock_timestamp(),
    FOREIGN KEY(scope,subject) REFERENCES limit_subjects ON DELETE CASCADE
);
CREATE INDEX limit_times ON limit_events(scope,subject,occurred);
CREATE INDEX limit_idle ON limit_subjects(touched);
