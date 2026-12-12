"""Versioned migrations in the qianyanIM cluster only. Administrator uses a local socket."""
import hashlib
import json
import re
import secrets
import sys
import bcrypt
import win32crypt

from cluster import APP, ENV, PG, ROOT, connect, run

ROOM = "50000000-0000-4000-8000-000000000001"
CREDENTIALS = ENV / "demo.dpapi"
MIGRATIONS = ROOT / "backend/src/main/resources/db/migration"

def accounts():
    if not CREDENTIALS.exists():
        passwords = {name:secrets.token_urlsafe(16) for name in ("alice","bob","charlie")}
        with CREDENTIALS.open("xb") as file:
            file.write(win32crypt.CryptProtectData(json.dumps(passwords).encode(), "001", None,None,None,0))
    return json.loads(win32crypt.CryptUnprotectData(CREDENTIALS.read_bytes(),None,None,None,0)[1])

def sql(db, query, database="qianyanim"):
    if not re.fullmatch(r"qianyanim(?:_[a-z0-9]+)?",database):
        raise ValueError(database)
    return run(db,PG+f"psql -XqAt -v ON_ERROR_STOP=1 -d {database}",
               ("SET search_path=im;\n"+query+"\n").encode())

def ensure_db(db,name):
    if not re.fullmatch(r"qianyanim_[a-z0-9]+",name):
        raise ValueError(name)
    if not sql(db,f"select 1 from pg_database where datname='{name}'"):
        sql(db,f"CREATE DATABASE {name}")
    sql(db,f"""REVOKE ALL ON DATABASE {name} FROM PUBLIC;
        GRANT CONNECT,TEMP ON DATABASE {name} TO im_app;
        ALTER ROLE im_app IN DATABASE {name} SET search_path TO im;
        CREATE SCHEMA IF NOT EXISTS im;
        GRANT USAGE ON SCHEMA im TO im_app;
        ALTER DEFAULT PRIVILEGES IN SCHEMA im GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO im_app;
    """,name)

TEST = "qianyanim_test005"

def prepare(db,name=TEST):
    if name not in (TEST,"qianyanim_e2e005"):
        raise ValueError("Only the dedicated test database can be prepared")
    ensure_db(db,name)
    migrate(db,name)
    line=f"hostssl {name} im_app {APP}/32 scram-sha-256"
    run(db,f"""if ! grep -Fxq '{line}' data/pg_hba.conf
then
 printf '%s\\n' '{line}' >> data/pg_hba.conf
fi""")
    print("test access",sql(db,"select pg_reload_conf()"),sql(db,"select count(*) from revisions",name))

def migrate(db,name,until=7):
    sql(db,"CREATE TABLE IF NOT EXISTS revisions(name text PRIMARY KEY, checksum text NOT NULL); REVOKE ALL ON revisions FROM im_app;",name)
    for path in sorted(MIGRATIONS.glob("V*.sql")):
        if int(path.name[1:4])>until: break
        content=path.read_text(encoding="utf-8")
        digest=hashlib.sha256(content.encode()).hexdigest()
        if not re.fullmatch(r"V[0-9]+__[a-z_]+\.sql",path.name):
            raise ValueError(path.name)
        sql(db,f"""BEGIN;
        LOCK TABLE revisions IN EXCLUSIVE MODE;
        SELECT EXISTS (SELECT FROM revisions WHERE name='{path.name}') AS applied \\gset
        \\if :applied
        DO $$ BEGIN
          IF EXISTS(SELECT FROM revisions WHERE name='{path.name}' AND checksum<>'{digest}')
          THEN RAISE EXCEPTION 'migration changed'; END IF;
        END $$;
        \\else
        {content}
        INSERT INTO revisions VALUES ('{path.name}','{digest}');
        \\endif
        COMMIT;
        """,name)
        if path.name.startswith("V001__") and name!="qianyanim":
            seed(db,name)

def seed(db,name):
    if sql(db,"select count(*) from accounts",name)=="0" and sql(db,"select count(*) from revisions",name)=="1":
        statements=["BEGIN;"]
        for key,label in zip(("alice","bob","charlie"),("林夏","周远","访客")):
            hashed=bcrypt.hashpw(accounts()[key].encode(),bcrypt.gensalt()).decode()
            statements.append(f"INSERT INTO accounts VALUES ('{key}','{label}','{hashed}');")
        statements.extend([f"INSERT INTO conversations(id) VALUES ('{ROOM}');",
                           f"INSERT INTO participants VALUES ('{ROOM}','alice'),('{ROOM}','bob');","COMMIT;"])
        sql(db,"\n".join(statements),name)

def summary(db,name):
    # Compare stable fields only. Do not export accounts, tokens or message bodies.
    return sql(db,"""select (select count(*) from messages),(select count(*) from outbox),
      (select md5(string_agg(row(id,display_name,password_hash)::text,'' order by id)) from accounts),
      (select md5(string_agg(row(token_hash,account_id,expires_at)::text,'' order by token_hash)) from sessions),
      (select md5(string_agg(row(id,conversation_id,client_id,sender_id,seq,body,created_at)::text,'' order by id)) from messages),
      (select md5(string_agg(row(id,last_seq)::text,'' order by id)) from conversations),
      (select md5(string_agg(row(conversation_id,account_id)::text,'' order by conversation_id,account_id)) from participants),
      (select md5(string_agg(message_id::text,'' order by message_id)) from outbox)""",name)

def verify_revisions(db,name,version):
    expected=[f"{f.name}|{hashlib.sha256(f.read_text(encoding='utf8').encode()).hexdigest()}"
              for f in sorted(MIGRATIONS.glob("V*.sql")) if int(f.name[1:4])<=version]
    actual=sql(db,"select name,checksum from revisions order by name",name).splitlines()
    if len(expected)!=version or actual!=expected:
        raise RuntimeError("Incompatible migration checksums")

def check_schema(db,name):
    verify_revisions(db,name,7)
    counts=sql(db,"""select (select count(*) from revisions),(select minimum from release_policy),
        (select count(*) from pg_constraint where conrelid='messages'::regclass and contype='u'),
        has_table_privilege('im_app','messages','select') and has_table_privilege('im_app','messages','insert'),
        has_schema_privilege('im_app','im','create'),has_table_privilege('im_app','release_policy','update');""",name)
    if counts!="7|5|2|t|f|f":
        raise RuntimeError("unexpected restored schema "+counts)
    if sql(db,"""select count(*) from conversations c join direct_pairs d on d.conversation_id=c.id left join read_baselines b on b.conversation_id=c.id
                 where b.floor_seq is null or b.floor_seq>c.last_seq or
                 (select count(*) from participant_read_state where conversation_id=c.id)<>2""",name)!="0":
        raise RuntimeError("Incomplete reading state")
    print("revisions,minimum,unique,write+read,ddl,policy_write",counts,flush=True)

def backup(db):
    name="before005-"+secrets.token_hex(6)
    run(db,PG+f"pg_dump -Fc qianyanim -f run/{name}.dump")
    print("backup",run(db,f"sha256sum run/{name}.dump"),flush=True)
    return name

def restore(db,dump,target):
    if not re.fullmatch("qianyanim_(restore|e2e)[0-9a-f]+",target): raise ValueError(target)
    sql(db,f"create database {target}")
    run(db,PG+f"pg_restore --exit-on-error -d {target} run/{dump}.dump")
    ensure_db(db,target)

def verify(db):
    suffix=secrets.token_hex(5)
    initial="qianyanim_check"+suffix
    restored="qianyanim_restore"+suffix
    ensure_db(db,initial)
    try:
        migrate(db,initial,1)
        sql(db,f"insert into sessions values('synthetic','alice',now()+interval '12 hours')",initial)
        for label,setup,undo,reason in [
            ("collision","insert into accounts values('ALICE','test','disabled')","delete from accounts where id='ALICE'","normalization conflict"),
            ("members",f"insert into participants values('{ROOM}','charlie')","delete from participants where account_id='charlie'","unrecognized direct"),
            ("duplicate","insert into conversations(id) values('00000000-0000-4000-8000-000000000010'); insert into participants select id,x from conversations,unnest(array['alice','bob']) x where last_seq=0 and id<>'"+ROOM+"'",
            f"delete from participants where conversation_id<>'{ROOM}'; delete from conversations where id<>'{ROOM}'","unrecognized direct")]:
            sql(db,setup,initial)
            try:
                migrate(db,initial)
                raise AssertionError("invalid migration accepted")
            except RuntimeError as e:
                if reason not in str(e): raise
                print("blocked",label,reason,flush=True)
            sql(db,undo,initial)
        migrate(db,initial,4)
        for setup,undo in [
            (f"insert into participants values('{ROOM}','charlie')","delete from participants where account_id='charlie'"),
            ("update conversations set last_seq=1","update conversations set last_seq=0")]:
            sql(db,setup,initial)
            try:
                migrate(db,initial)
                raise AssertionError("invalid reading state accepted")
            except RuntimeError as e:
                if "invalid reading baseline" not in str(e): raise
                assert sql(db,"select minimum,to_regclass('read_baselines') is null from release_policy",initial)=="2|t"
                verify_revisions(db,initial,4)
                print("invalid baseline blocked, 4/2 retained",flush=True)
            sql(db,undo,initial)
        before=summary(db,initial)
        migrate(db,initial)
        assert before==summary(db,initial)
        check_schema(db,initial)
        dump=backup(db)
        restore(db,dump,restored)
        before=summary(db,restored)
        migrate(db,restored)
        check_schema(db,restored)
        sql(db,"update relationships set friends=false,revision=revision+1 where lo='alice' and hi='bob'",restored)
        migrate(db,restored)
        assert sql(db,"select friends from relationships where lo='alice' and hi='bob'",restored)=="f"
        assert summary(db,restored)==before
        print("preserved",before,"repeat without resurrection",flush=True)
    finally:
        for name in (initial,restored):
            sql(db,f"DROP DATABASE IF EXISTS {name}")
        print("temporary databases removed")

def maintenance(db):
    from release import CURRENT,checked,stop,validate_staged,STAGED,validate
    from runtime import digest
    with connect(3) as app:
        validate_staged(app)
        if STAGED.with_suffix(".verified").read_text()!=digest(STAGED):
            raise RuntimeError("Staged verification required")
        if validate(app,checked(CURRENT.read_text()))["isolated"]:
            raise RuntimeError("Restore demo first")
        prior=sql(db,"select count(*) from revisions")
        if prior=="6":
            import requests
            from release import ORIGIN
            s=requests.Session()
            s.trust_env=False
            resp=s.post((ENV/"app-url").read_text().strip()+"/api/v2/session",
                        headers={"Origin":ORIGIN,"X-QY-Request":"1"},verify=str(ENV/"app.crt"),
                        json={"username":"alice","password":accounts()["alice"]},timeout=10)
            resp.raise_for_status()
            token=s.cookies["qy_session"].encode()
            (ENV/"migration.dpapi").write_bytes(win32crypt.CryptProtectData(token,"migration",None,None,None,0))
        stop(app,checked(CURRENT.read_text()))
        before=summary(db,"qianyanim")
        dump=backup(db)
        scratch="qianyanim_restore"+secrets.token_hex(5)
        try:
            restore(db,dump,scratch)
            assert summary(db,scratch)==before
            migrate(db,scratch)
            check_schema(db,scratch)
            assert summary(db,scratch)==before
        finally:
            sql(db,f"drop database if exists {scratch}")
        migrate(db,"qianyanim")
        migrate(db,"qianyanim")
        check_schema(db,"qianyanim")
        if prior=="4":
            assert sql(db,"""select count(*) from read_baselines b join conversations c on c.id=b.conversation_id
                join participant_read_state s on s.conversation_id=c.id
                where b.floor_seq<>c.last_seq or s.share_enabled or s.read_seq<>0""")=="0"
        assert summary(db,"qianyanim")==before
        print("maintenance verified",before,flush=True)

if __name__=="__main__":
    with connect(2) as db:
        if sys.argv[1]=="prepare":
            prepare(db)
        elif sys.argv[1]=="verify":
            verify(db)
        elif sys.argv[1]=="migrate":
            maintenance(db)
