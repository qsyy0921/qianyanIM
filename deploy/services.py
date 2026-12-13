"""006 isolated service roles. Uses the existing project's TLS cluster and controller."""
import json
import secrets
import sys
import win32crypt
from cluster import APP, ENV, ROOT, STORAGE, connect, run
from database import sql, ensure_db, migrate, check_schema

ROLES=('identity','social','groups','messaging','inbox','realtime')
PORTS={r:18610+i for i,r in enumerate(ROLES)}
TEST='qianyanim_test006'
LIVE='qianyanim_e2e006'
COPY='qianyanim_restore006'
TWIN='qianyanim_restore006a'
HOME=STORAGE/'evidence/006'
PATHS={'identity':'','social':'q6_directory,q6_pairs,','groups':'',
       'messaging':'q6_roster,q6_floor,','inbox':'q6_directory,q6_pairs,q6_summary,',
       'realtime':'q6_pairs,q6_roster,'}

def allowed(name):
    if name not in (TEST,LIVE,COPY,TWIN):
        raise ValueError('expected 006 isolation database')

def keys():
    file=ENV/'services006.dpapi'
    if not file.exists():
        payload={r:secrets.token_urlsafe(40) for r in ROLES}
        payload['calls']={a+'-'+b:secrets.token_urlsafe(36) for a in ROLES for b in ROLES if a!=b}
        with file.open('xb') as f:
            f.write(win32crypt.CryptProtectData(json.dumps(payload).encode(),'006',None,None,None,0))
    return json.loads(win32crypt.CryptUnprotectData(file.read_bytes(),None,None,None,0)[1])

def provision(db,name):
    allowed(name)
    check_schema(db,name)
    passwords=keys()
    statements=['begin;']
    users=[]
    for role in ROLES:
        user='q6_'+role
        users.append(user)
        statements.append(f"""
        do $$ begin
          if not exists(select from pg_roles where rolname='{user}') then
             create role {user} login nosuperuser nocreatedb nocreaterole noinherit;
          end if;
        end $$;
        alter role {user} password '{passwords[role]}';
        grant connect on database {name} to {user};
        grant usage on schema im to {user};
        alter role {user} in database {name} set search_path to {PATHS[role]}im;
        """)
    try:
        sql(db,'\n'.join(statements)+'\ncommit;',name)
    except RuntimeError:
        raise RuntimeError('service role initialization failed') from None
    sql(db,(ROOT/'deploy/contracts.sql').read_text(encoding='utf8'),name)
    if name==TEST:
        sql(db,'grant execute on all functions in schema im to im_app',name)
    else:
        sql(db,f"revoke connect on database {name} from im_app",name)
    line=f"hostssl {name} {','.join(users) if name!=TEST else 'im_app'} {APP}/32 scram-sha-256"
    run(db,f"""if ! grep -Fxq '{line}' data/pg_hba.conf; then
    printf '%s\\n' '{line}' >> data/pg_hba.conf
    fi""")
    assert sql(db,'select pg_reload_conf()',name)=='t'
    audit(db,name)

def audit(db,name):
    allowed(name)
    tables={'identity':'accounts sessions','social':'relationships friend_requests social_operations',
            'groups':'chat_groups group_invitations group_members group_operations',
            'messaging':'messages outbox conversations participants direct_pairs',
            'inbox':'participant_read_state personal_views read_baselines'}
    count=0
    for role in ROLES:
        private=[t for owner,group in tables.items() if role!=owner for t in group.split()]
        # Execute statements as the actual role. Even an empty query checks the table ACL.
        sql(db,f"""begin;
        set local role q6_{role};
        do $$ declare t text;
        begin
          foreach t in array string_to_array('{' '.join(private)}',' ') loop
            begin
              execute format('select * from im.%I limit 0',t);
              raise exception 'unexpected read on %',t;
            exception when insufficient_privilege then null; end;
            begin
              execute format('delete from im.%I where false',t);
              raise exception 'unexpected delete on %',t;
            exception when insufficient_privilege then null; end;
            if has_any_column_privilege('im.'||t,'select,insert,update') then
              raise exception 'unexpected column privilege %',t;
            end if;
          end loop;
        end $$;
        rollback;""",name)
        count+=len(private)
    print('cross-domain private table reads/deletes denied and column grants checked:',count,flush=True)

def prepare(db,name=TEST):
    if name not in (TEST,LIVE): raise ValueError('only disposable test databases can be seeded')
    ensure_db(db,name)
    migrate(db,name)
    provision(db,name)

if __name__=='__main__':
    if sys.argv[1:]==['prepare']:
        with connect(2) as db: prepare(db)
    else: raise ValueError('prepare')
