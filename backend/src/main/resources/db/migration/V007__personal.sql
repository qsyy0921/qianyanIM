DO $$ BEGIN
 IF (SELECT minimum FROM release_policy) IS DISTINCT FROM 4
 THEN RAISE EXCEPTION 'expected group policy'; END IF;
END $$;
CREATE TABLE personal_views (
 conversation_id uuid NOT NULL,
 account_id text NOT NULL,
 generation bigint NOT NULL CHECK(generation>=0),
 pinned boolean NOT NULL DEFAULT false,
 muted boolean NOT NULL DEFAULT false,
 archive_through bigint CHECK(archive_through>=0),
 cleared_through bigint NOT NULL DEFAULT 0 CHECK(cleared_through>=0),
 version bigint NOT NULL DEFAULT 0 CHECK(version>=0),
 PRIMARY KEY(conversation_id,account_id,generation),
 FOREIGN KEY(conversation_id,account_id) REFERENCES participants
);
REVOKE DELETE ON personal_views FROM im_app;
ALTER TABLE messages ADD COLUMN recalled_at timestamptz;
ALTER TABLE conversations ADD COLUMN content_revision bigint NOT NULL DEFAULT 0 CHECK(content_revision>=0);
UPDATE release_policy SET minimum=5;
