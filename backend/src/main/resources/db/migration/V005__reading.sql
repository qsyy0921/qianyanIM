-- Applied under maintenance in the same transaction as the revision record.
DO $$ BEGIN
 IF (SELECT minimum FROM release_policy) IS DISTINCT FROM 2 OR EXISTS (
    SELECT 1 FROM conversations c LEFT JOIN direct_pairs d ON d.conversation_id=c.id
    WHERE d.lo IS NULL OR c.last_seq <> coalesce(
        (SELECT max(seq) FROM messages WHERE conversation_id=c.id),0)
    OR (SELECT array_agg(account_id ORDER BY account_id COLLATE "C")
        FROM participants WHERE conversation_id=c.id) IS DISTINCT FROM ARRAY[d.lo,d.hi])
 THEN RAISE EXCEPTION 'invalid reading baseline'; END IF;
END $$;

CREATE TABLE read_baselines (
    conversation_id uuid PRIMARY KEY REFERENCES conversations,
    floor_seq bigint NOT NULL CHECK (floor_seq >= 0)
);
CREATE TABLE participant_read_state (
    conversation_id uuid NOT NULL REFERENCES read_baselines,
    account_id text NOT NULL,
    read_seq bigint NOT NULL DEFAULT 0 CHECK (read_seq >= 0),
    preference_version bigint NOT NULL DEFAULT 0 CHECK (preference_version >= 0),
    share_enabled boolean NOT NULL DEFAULT false,
    share_after_seq bigint CHECK (share_after_seq >= 0),
    share_friend_epoch bigint CHECK (share_friend_epoch > 0),
    PRIMARY KEY (conversation_id,account_id),
    FOREIGN KEY (conversation_id,account_id) REFERENCES participants,
    CHECK (share_enabled = (share_after_seq IS NOT NULL)
       AND share_enabled = (share_friend_epoch IS NOT NULL))
);
REVOKE ALL ON read_baselines,participant_read_state FROM im_app;
GRANT SELECT,INSERT ON read_baselines,participant_read_state TO im_app;
GRANT UPDATE(read_seq,preference_version,share_enabled,share_after_seq,share_friend_epoch)
    ON participant_read_state TO im_app;
CREATE INDEX messages_by_sender ON messages(conversation_id,sender_id,seq);
INSERT INTO read_baselines SELECT id,last_seq FROM conversations;
INSERT INTO participant_read_state(conversation_id,account_id)
    SELECT conversation_id,account_id FROM participants;
UPDATE release_policy SET minimum=3;
