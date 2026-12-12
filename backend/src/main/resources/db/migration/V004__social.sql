DO $$ BEGIN
 IF EXISTS (SELECT 1 FROM conversations c WHERE
    c.id <> '50000000-0000-4000-8000-000000000001' OR
    (SELECT array_agg(account_id ORDER BY account_id) FROM participants WHERE conversation_id=c.id)
      IS DISTINCT FROM ARRAY['alice','bob'])
 THEN RAISE EXCEPTION 'unrecognized direct conversation'; END IF;
END $$;
CREATE TABLE relationships (
 lo text COLLATE "C" REFERENCES accounts, hi text COLLATE "C" REFERENCES accounts,
 friends boolean NOT NULL DEFAULT false, lo_block boolean NOT NULL DEFAULT false,
 hi_block boolean NOT NULL DEFAULT false, revision bigint NOT NULL DEFAULT 0,
 lo_version bigint NOT NULL DEFAULT 0, hi_version bigint NOT NULL DEFAULT 0,
 epoch bigint NOT NULL DEFAULT 0, PRIMARY KEY(lo,hi), CHECK(lo<hi),
 CHECK(NOT friends OR (NOT lo_block AND NOT hi_block AND epoch>0))
);
CREATE INDEX relationship_hi ON relationships(hi);
CREATE TABLE direct_pairs (
 lo text COLLATE "C", hi text COLLATE "C", conversation_id uuid NOT NULL UNIQUE REFERENCES conversations,
 PRIMARY KEY(lo,hi), FOREIGN KEY(lo,hi) REFERENCES relationships
);
CREATE TABLE friend_requests (
 id uuid PRIMARY KEY, lo text COLLATE "C", hi text COLLATE "C", sender text NOT NULL REFERENCES accounts,
 status text NOT NULL CHECK(status IN ('PENDING','ACCEPTED','REJECTED','WITHDRAWN','BLOCKED')),
 created_at timestamptz NOT NULL DEFAULT clock_timestamp(), decided_at timestamptz,
 CHECK(sender IN (lo,hi)), FOREIGN KEY(lo,hi) REFERENCES relationships
);
CREATE UNIQUE INDEX pending_pair ON friend_requests(lo,hi) WHERE status='PENDING';
CREATE INDEX rejected_direction ON friend_requests(lo,hi,sender,decided_at) WHERE status='REJECTED';
CREATE TABLE social_operations (
 actor text REFERENCES accounts, operation_id uuid, fingerprint text NOT NULL,
 result text NOT NULL, PRIMARY KEY(actor,operation_id)
);
ALTER TABLE messages ADD COLUMN friend_epoch bigint NOT NULL DEFAULT 1;
INSERT INTO relationships(lo,hi,friends,epoch,revision)
 SELECT 'alice','bob',true,1,1 FROM conversations;
INSERT INTO direct_pairs SELECT 'alice','bob',id FROM conversations;
CREATE TABLE release_policy (singleton boolean PRIMARY KEY CHECK(singleton), minimum integer NOT NULL);
INSERT INTO release_policy VALUES (true,2);
REVOKE ALL ON release_policy FROM im_app;
GRANT SELECT ON release_policy TO im_app;
