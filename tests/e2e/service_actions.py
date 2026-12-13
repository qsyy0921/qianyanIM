"""006 disposable fault actions, restricted to the synthetic database."""
import json
import os
import time
import uuid
import requests
import fleet
from cluster import APP, ENV, connect, run
from database import sql
from runtime import ENGINE
from services import ROLES, PORTS, LIVE

def pids(app):
    return {s["id"]:s["pid"] for s in json.loads(run(app,f'{ENGINE} list --format json',admin=True)) if s["status"]=="running"}

def action(mode,args):
    if os.environ.get('QY_SIX')!='1': raise ValueError('006 only')
    state=fleet.read()
    if state['db']!=LIVE: raise ValueError('synthetic data only')
    with connect(2) as db,connect(3) as app:
        def query(q): return sql(db,q,LIVE)
        if mode=='deny':
            with requests.Session() as session:
                session.trust_env=False
                for role,uri in [('identity','login'),('groups','member'),('realtime','hint')]:
                    for caller in ['','messaging']:
                        headers={'X-QY-Caller':caller,'Authorization':'Bearer invalid'} if caller else {}
                        result=session.post(f'https://{APP}:{PORTS[role]}/internal/{uri}',data='available',
                            headers={'Content-Type':'text/plain',**headers},timeout=3,verify=str(ENV/'app.crt'))
                        assert result.status_code==403
            return 6
        if mode in ('pairCut','pairHeal'):
            if mode=='pairCut':
                query("""create function im.interrupt_pair() returns trigger language plpgsql as $$
                    begin raise exception 'injected interruption'; end $$;
                    create trigger interrupt_pair before insert on im.direct_pairs
                    for each row execute function im.interrupt_pair()""")
            else:
                query('drop trigger interrupt_pair on im.direct_pairs; drop function im.interrupt_pair()')
            return query("""select count(*),(select count(*) from conversations),
                (select count(*) from relationships where friends),
                (select count(*) from participant_read_state) from direct_pairs""")
        if mode=='hint':
            import requests as req
            from services import keys
            room=str(uuid.UUID(args[0]))
            seq,epoch=map(int,args[1:3])
            with req.Session() as session:
                session.trust_env=False
                r=session.post(f"https://{APP}:{PORTS['realtime']}/internal/hint",timeout=4,verify=str(ENV/'app.crt'),
                  headers={'Content-Type':'text/plain','X-QY-Caller':'messaging',
                    'Authorization':'Bearer '+keys()['calls']['messaging-realtime']},data=f'{room} {seq} {epoch}')
                assert r.status_code==200
            return True
        role=args[0]
        if role not in ROLES: raise ValueError(role)
        if mode=='cutWrite':
            assert role=='messaging'
            marker={'before':600601,'after':600602}[args[1]]
            for _ in range(60):
                if query(f"""select count(*) from pg_locks join pg_stat_activity using(pid)
                  where datname=current_database() and usename='q6_messaging'
                    and locktype='advisory' and objid={marker} and granted""")=='1': break
                time.sleep(.06)
            else: raise RuntimeError('no writer at commit boundary')
        current=state['running'].get(role)
        before=pids(app)
        others={n:pid for n,pid in before.items() if n!=current}
        if len(others)!=5: raise RuntimeError('unexpected peer count')
        if mode=='down': target=None
        elif mode=='up' or mode=='cutWrite': target=state['bundles'][role]
        elif mode=='normal': target=fleet.bundle(app,role,LIVE)
        else: raise ValueError(mode)
        start=time.monotonic()
        fleet.switch(app,state,role,target)
        after=pids(app)
        assert others=={n:pid for n,pid in after.items() if n!=target}
        return dict(otherPidsStable=len(others),elapsedMs=round(1000*(time.monotonic()-start)),
                    oldPid=before.get(current),newPid=after.get(target))
