"""Test controller. Stdout is a private pipe to the local Playwright process."""
import contextlib
import json
import re
import secrets
import shutil
import sys
import time
import uuid
import zipfile
from pathlib import Path

sys.path.insert(0,str(Path(__file__).resolve().parents[2]/"deploy"))
from cluster import ROOT, STORAGE, connect, run, baseline
from database import accounts, sql as raw_sql, prepare
import os
SIX=os.environ.get('QY_SIX')=='1'
if SIX:
    import fleet
    from services import LIVE,prepare
ISOLATED=LIVE if SIX else 'qianyanim_e2e005'
def sql(db,query):
    return raw_sql(db,query,ISOLATED)
from release import CURRENT, JAR, activate, checked, start, stop, validate
RESTORE=STORAGE/"evidence/005/restore-instance"
from runtime import config, digest, inspect, pack, stage

def query(db,ids):
    values=",".join("'"+str(uuid.UUID(i))+"'" for i in ids)
    rows=sql(db,f"""select coalesce(json_agg(t),'[]'::json) from
      (select m.client_id as client,m.id as id,m.seq,m.sender_id as sender,
         extract(epoch from m.created_at)*1000 as ms,md5(m.body) as checksum,
         (select count(*) from outbox o where o.message_id=m.id) as events
       from messages m where m.client_id in ({values}) order by seq) t""")
    return json.loads(rows)

def observe(ids,markers):
    with connect(3) as app,connect(2) as db:
        baseline(app)
        baseline(db)
        logs=run(app,"cat logs/qy001-*.log")
        metrics=run(db,"curl -sfG --data-urlencode 'query={__name__=~\"im_.*|hikaricp_connections.*|up\"}' http://127.0.0.1:19090/api/v1/query")
        samples=json.loads(metrics)["data"]["result"]
        values={s["metric"]["__name__"]+s["metric"].get("outcome",s["metric"]["job"] if s["metric"]["__name__"]=="up" else ""):
                float(s["value"][1]) for s in samples}
        if SIX:
            app_targets=[s for s in samples if s['metric']['__name__']=='up' and s['metric']['job']=='qianyanim-001-app']
            values['ready_services']=sum(int(s['value'][1]) for s in app_targets)
        report=dict(stored=int(sql(db,"select count(*) from messages")),metrics=values,
          leaks=sum(m in logs or m in metrics for m in markers+list(accounts().values()) if m),
          traces=[line for line in logs.splitlines() if any(i in line for i in ids)
                  and ("Telemetry " in line or "Outbox notified" in line)])
        if report["leaks"]: report["traces"]=[]
        return report

def transition(mode):
    before=checked(CURRENT.read_text())
    jar=ROOT/"backend/target"/JAR
    if mode!="restore" and not jar.is_file(): raise RuntimeError("Build the local candidate first")
    inspect()
    with connect(3) as app:
        started=time.time()
        previous=validate(app,before)
        if mode=="restart" and not previous["isolated"]:
            raise RuntimeError("Restart only allowed in isolation")
        if mode!="restore" and not previous["isolated"]:
            RESTORE.parent.mkdir(exist_ok=True)
            RESTORE.write_text(before)
        if mode=="restart":
            stop(app,before,True)
            start(app,before)
        elif mode=="restore":
            if previous["isolated"]:
                target=checked(RESTORE.read_text())
                if validate(app,target)["isolated"]:
                    raise RuntimeError("Expected normal demo release")
                activate(app,target)
        else:
            name="qy001-"+mode+"-"+secrets.token_hex(4)
            if mode in ("fault","rollback"):
                path=STORAGE/"tmp"/(name+".jar")
                if mode=="fault":
                    shutil.copy(jar,path)
                    with zipfile.ZipFile(path,"a") as z:
                        classes=list((jar.parent/"test-classes/im/qianyan").glob("FaultDataSource*.class"))
                        assert len(classes)>=2
                        for f in classes:
                            z.write(f,"BOOT-INF/classes/im/qianyan/"+f.name)
                else:
                    path.write_bytes(b"invalid test jar")
                jar=path
            stage(app,pack(name,jar,isolated=True))
            try:
                activate(app,name)
                assert mode!="rollback"
            except RuntimeError as e:
                if mode!="rollback" or "Readiness failed" not in str(e): raise
                assert CURRENT.read_text()==before
        after=checked(CURRENT.read_text())
        mounts=json.loads(run(app,"cat releases/"+after+"/config.json"))["mounts"]
        assert mounts==config(after,False)["mounts"]
        return dict(before=before,after=after,start=started,ready=time.time(),
                    mounts=[m["destination"] for m in mounts])

def split_transition(mode):
    role='messaging'
    with connect(2) as db,connect(3) as app:
        started=time.time()
        before=CURRENT.read_text()
        if fleet.STATE.exists():
            state=fleet.read()
            assert state['db']==LIVE
            before=state['running'][role]
        if mode=='restore':
            fleet.restore(app,db)
            after=CURRENT.read_text()
        elif not fleet.STATE.exists():
            assert mode in ('fault','replace')
            state=fleet.begin(app,db,LIVE,mode=='fault')
            after=state['running'][role]
        elif mode in ('restart','replace'):
            after=before if mode=='restart' else fleet.bundle(app,role,LIVE)
            fleet.switch(app,state,role,after)
        else:
            assert mode in ('rollback','oldFallback')
            bad=fleet.bundle(app,role,LIVE,broken=True)
            try:
                fleet.switch(app,state,role,bad)
                raise AssertionError('invalid release started')
            except RuntimeError as ex:
                if 'stopped '+bad not in str(ex): raise
            after=fleet.read()['running'][role]
            assert after==before
            if mode=='oldFallback':
                old=next(p.parent.name for p in (STORAGE/'releases').glob('*/manifest.json')
                         if json.loads(p.read_text()).get('jar') and 'authorization' not in json.loads(p.read_text())
                         and not any(t in p.parent.name for t in ('fault','rollback')))
                try:
                    validate(app,old,staging=True)
                    raise AssertionError('unsupported release')
                except RuntimeError as ex:
                    if 'Incompatible' not in str(ex): raise
                return dict(legacyRejected=True,retained=after,repaired=time.time()-started)
        return dict(before=before,after=after,start=started,ready=time.time())

def main():
    mode=sys.argv[1]
    if SIX and mode.startswith('six-'):
        import service_actions
        with contextlib.redirect_stdout(sys.stderr): return service_actions.action(mode[4:],sys.argv[2:])
    if SIX and mode in ('oldFallback','fault','restart','replace','rollback','restore'):
        with contextlib.redirect_stdout(sys.stderr): return split_transition(mode)
    if mode=="prepare":
        with connect(2) as db,contextlib.redirect_stdout(sys.stderr):
            prepare(db,ISOLATED)
            return sql(db,"select count(*) from revisions")
    if mode=="cleanup":
        from release import validate
        with connect(3) as app,connect(2) as db:
            if validate(app,CURRENT.read_text())["isolated"]:
                raise RuntimeError("Restore the demo first")
            if SIX and fleet.STATE.exists(): raise RuntimeError('active rehearsal')
            raw_sql(db,"DROP DATABASE IF EXISTS "+ISOLATED)
            return True
    if mode=="legacy":
        from database import migrate,summary
        with connect(2) as db:
            before=summary(db,ISOLATED)
            migrate(db,ISOLATED)
            if summary(db,ISOLATED)!=before: raise RuntimeError("legacy data changed")
            return sql(db,"select friends,epoch from relationships where lo='alice' and hi='bob'")
    if mode=="oldFallback":
        from release import validate
        from runtime import ENGINE
        with connect(3) as app,contextlib.redirect_stdout(sys.stderr):
            active=checked(CURRENT.read_text())
            if not validate(app,active)["isolated"]: raise RuntimeError("isolated only")
            old=next((p.parent.name for p in (STORAGE/"releases").glob("*/manifest.json")
                     if json.loads(p.read_text()).get("jar") and
                     "authorization" not in json.loads(p.read_text()) and
                     not any(t in p.parent.name for t in ("fault","rollback"))),None)
            if not old: raise RuntimeError("No legacy release")
            name="qy001-rollback-"+secrets.token_hex(4)
            path=STORAGE/"tmp"/(name+".jar")
            path.write_bytes(b"invalid test jar")
            stage(app,pack(name,path,isolated=True))
            began=time.time()
            try:
                activate(app,name,fallback=old)
                raise AssertionError("invalid release accepted")
            except RuntimeError as err:
                if "Incompatible" not in str(err) or not err.__context__ or "Readiness" not in str(err.__context__):
                    raise
                assert not run(app,f"{ENGINE} list -q",admin=True)
                stopped=time.time()
            finally:
                start(app,active)
            return dict(legacyRejected=True,empty=True,stopped=stopped-began,repaired=time.time()-began)
    if mode=="ageWindow":
        with connect(2) as db:
            sql(db,"update limit_events set occurred=now()-interval '10 minutes' where scope in ('registration','login')")
            return True
    if mode=="replay":
        client=uuid.UUID(sys.argv[2])
        with connect(2) as db:
            return sql(db,f"update outbox set sent_at=null,available_at=now(),quarantined=false where message_id=(select id from messages where client_id='{client}') returning attempts")
    if mode=="clearDemoSessions":
        with connect(2) as db:
            sql(db,"update sessions set revoked_at=now() where account_id in ('alice','bob','charlie') and revoked_at is null")
            return True
    if mode=="resetWindow":
        with connect(2) as db:
            sql(db,"delete from limit_events where scope='registration'")
            return True
    if mode=="account":
        account=sys.argv[2]
        if not re.fullmatch(r"qy[a-f0-9]{8}[a-z]",account): raise ValueError("synthetic account required")
        with connect(2) as db:
            return sql(db,f"""select count(*),(select count(*) from sessions where account_id='{account}' and revoked_at is null
                and expires_at>clock_timestamp()) from accounts where id='{account}'""")
    if mode=="expire":
        sid=uuid.UUID(sys.argv[2])
        with connect(2) as db:
            return sql(db,f"""update sessions set issued_at=now()-interval '12 hours'+interval '3 seconds',
               expires_at=now()+interval '3 seconds' where session_id='{sid}' and account_id like 'qy%'
               returning extract(epoch from expires_at-issued_at)::int""")
    if mode=="pair":
        room=uuid.UUID(sys.argv[2])
        with connect(2) as db:
            return sql(db,f"""select friends,epoch,revision,last_seq,
                (select count(*) from participants where conversation_id=c.id),
                (select count(*) from friend_requests where lo=r.lo and hi=r.hi and status='PENDING')
                from conversations c join direct_pairs d on d.conversation_id=c.id
                join relationships r using(lo,hi) where c.id='{room}'""")
    if mode=="credentials":
        if sys.stdout.isatty(): raise RuntimeError("Use the browser runner")
        return accounts()
    if mode=="snapshot":
        with connect(2) as db:
            baseline(db)
            return query(db,sys.argv[2:]) if sys.argv[2:] else sql(db,
             "select count(*),(select count(*) from outbox) from messages")
    if mode=="series":
        with connect(2) as db:
            seconds=min(600,max(5,int(sys.argv[2])))
            series_query='{__name__=~"im_connections|im_lock_waiting|im_stored_messages|hikaricp_connections_active|hikaricp_connections_pending|process_cpu_usage|process_resident_memory_bytes",job="qianyanim-001-app"}'
            raw=run(db,f"curl -sfG --data-urlencode 'query={series_query}[{seconds}s]' http://127.0.0.1:19090/api/v1/query")
            return {s["metric"]["__name__"]:s["values"] for s in json.loads(raw)["data"]["result"]}
    if mode=="observe": return observe(sys.argv[2:],json.load(sys.stdin))
    if mode=="baseline": return inspect()
    if mode in ("fault","restore","replace","restart","rollback"):
        with contextlib.redirect_stdout(sys.stderr): return transition(mode)
    raise ValueError(mode)

if __name__=="__main__":
    print(json.dumps(main()))
