DO $$ BEGIN
 IF (SELECT minimum FROM release_policy) IS DISTINCT FROM 3
 THEN RAISE EXCEPTION 'expected reading policy'; END IF;
END $$;

CREATE TABLE chat_groups (
 conversation_id uuid PRIMARY KEY REFERENCES conversations,
 owner_id text NOT NULL REFERENCES accounts,
 name text NOT NULL CHECK(char_length(name) BETWEEN 1 AND 32),
 dissolved boolean NOT NULL DEFAULT false
);

-- Participants are permanent message authors. Only this table grants current group access.
CREATE TABLE group_members (
 conversation_id uuid REFERENCES chat_groups,
 account_id text,
 active boolean NOT NULL DEFAULT true,
 generation bigint NOT NULL DEFAULT 1 CHECK(generation > 0),
 joined_after bigint NOT NULL DEFAULT 0 CHECK(joined_after >= 0),
 read_seq bigint NOT NULL DEFAULT 0 CHECK(read_seq >= 0),
 PRIMARY KEY(conversation_id,account_id),
 FOREIGN KEY(conversation_id,account_id) REFERENCES participants
);
CREATE INDEX active_groups_by_member ON group_members(account_id) WHERE active;

CREATE TABLE group_invitations (
 id uuid PRIMARY KEY,
 conversation_id uuid NOT NULL REFERENCES chat_groups,
 invitee text NOT NULL REFERENCES accounts,
 friend_epoch bigint NOT NULL CHECK(friend_epoch > 0),
 status text NOT NULL CHECK(status IN ('pending','accepted','rejected','expired'))
);
CREATE UNIQUE INDEX pending_group_invitation ON group_invitations(invitee,conversation_id) WHERE status='pending';

CREATE TABLE group_operations (
 actor text REFERENCES accounts, operation_id uuid, fingerprint text NOT NULL,
 result uuid NOT NULL, PRIMARY KEY(actor,operation_id)
);
REVOKE DELETE ON chat_groups,group_members,group_invitations,group_operations FROM im_app;
REVOKE UPDATE ON group_operations FROM im_app;
UPDATE release_policy SET minimum=4;
