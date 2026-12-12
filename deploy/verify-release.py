"""Build in two empty directories, checking continuity on the same data node."""
import hashlib,sys,secrets,win32crypt
import json
import time
import uuid
import zipfile
import requests
from cluster import ENV, ROOT, STORAGE, connect
from database import ROOM, accounts
from release import ORIGIN, build_local, activate, inspect, prepare_runtime, STAGED, CURRENT, validate_staged, validate
from runtime import pack,stage,digest

def client(name):
    s=requests.Session()
    s.trust_env=False
    s.verify=str(ENV/"app.crt")
    s.headers.update({"Origin":ORIGIN,"X-QY-Request":"1"})
    base=(ENV/"app-url").read_text().strip()+"/api/v2"
    r=s.post(base+"/session",json={"username":name,"password":accounts()[name]},timeout=10)
    assert r.status_code==200, r.status_code
    s.headers["X-QY-Session"]=r.json()["sessionId"]
    return s,base+f"/conversations/{ROOM}/messages"

def send(s,url,body):
    r=s.put(url+"/"+str(uuid.uuid4()),json={"text":body,"friendEpoch":"1"},timeout=10)
    assert r.status_code==201, r.status_code
    m=r.json()
    assert m.pop("text")==body
    return m

def history(s,url,m):
    r=s.get(url,params={"after":int(m["seq"])-1},timeout=10)
    assert r.status_code==200
    assert r.json()["items"][0]["messageId"]==m["messageId"]

def source(path,production=False):
    h=hashlib.sha256()
    for f in sorted(path.rglob("*")):
        if production and f.name=="AGENTS.md": continue
        if f.is_file() and "target" not in f.relative_to(path).parts:
            h.update(f.relative_to(path).as_posix().encode())
            h.update(f.read_bytes())
    return h.hexdigest()

def build():
    records=[]
    version=source(ROOT/"backend")
    current=CURRENT.read_text()
    for i in range(2):
        started=time.time()
        print(inspect(),flush=True)
        jar=build_local()
        assert source(jar.parents[1])==version
        assert digest(jar)==digest(ROOT/"backend/target"/jar.name)
        with zipfile.ZipFile(jar) as z:
            assert not any("Fault" in n or "Test.class" in n for n in z.namelist())
        with connect(3) as app:
            prepare_runtime(app)
            name=stage(app,pack("qy001-"+secrets.token_hex(5),jar))
            manifest=validate(app,name,staging=True)
            assert CURRENT.read_text()==current
        record=dict(instance=name,source=version,web=source(ROOT/"web/dist"),build=jar.parents[2].name,manifest=manifest,
                    started=started,elapsed=round(time.time()-started,2))
        records.append(record)
        print(record,flush=True)
    STAGED.write_text(json.dumps(records,indent=2))

def isolated():
    from database import prepare,backup,restore,sql,summary,check_schema,migrate
    target="qianyanim_e2e005"
    with connect(3) as app,connect(2) as db:
        records=validate_staged(app)
        before=CURRENT.read_text()
        if validate(app,before)["isolated"]:
            raise RuntimeError("Restore demo before verifying candidates")
        if sql(db,f"select 1 from pg_database where datname='{target}'"):
            raise RuntimeError("Archive prior test evidence and clean the isolated database first")
        saved=summary(db,"qianyanim")
        restore(db,backup(db),target)
        prepare(db,target)
        check_schema(db,target)
        assert summary(db,target)==saved
        high=int(sql(db,f"select last_seq from conversations where id='{ROOM}'",target))
        assert sql(db,f"select floor_seq from read_baselines where conversation_id='{ROOM}'",target)==str(high)
        try:
            for i,record in enumerate(records):
                jar=STORAGE/"tmp"/record["build"]/"backend/target/qianyan-0.1.0.jar"
                assert digest(jar)==record["manifest"]["jar"]
                assert source(ROOT/"web/dist")==record["web"]
                test=stage(app,pack("qy001-check-"+secrets.token_hex(5),jar,isolated=True))
                activate(app,test)
                assert validate(app,test)["isolated"]
                if not i:
                    sender,url=client("alice")
                    message=send(sender,url,"升级后首条")
                    assert int(message["seq"])==high+1
                    migrate(db,target)
                    continue
                history(sender,url,message)
                receiver,url=client("bob")
                history(receiver,url,message)
                endpoint=(ENV/"app-url").read_text().strip()+"/api/v3"
                def current(session):
                    r=session.get(endpoint+"/workspace",params={"activeRoom":ROOM},timeout=8)
                    assert r.status_code==200
                    return next(row for row in r.json()["rooms"] if row["id"]==ROOM)
                row=current(receiver)
                assert row["unread"]=="1" and row["readThrough"]=="0"
                assert row["firstUnreadSeq"]==message["seq"] and not row["myReceipt"]["enabled"]
                data=dict(throughSeq=message["seq"],throughMessageId=message["messageId"])
                assert receiver.put(endpoint+f"/conversations/{ROOM}/read-position",json=data,timeout=8).status_code==200
                assert current(receiver)["unread"]=="0" and current(sender)["acknowledged"] is None
                # Reopen after another initialization and instance restart, with a new device cursor.
                migrate(db,target)
                activate(app,test)
                fresh,url=client("bob")
                history(fresh,url,message)
                assert current(fresh)["unread"]=="0" and current(fresh)["readThrough"]==message["seq"]
                assert sql(db,f"select floor_seq from read_baselines where conversation_id='{ROOM}'",target)==str(high)
                assert current(sender)["acknowledged"] is None
                reply=send(receiver,url,"接替成功")
                history(sender,url,reply)
                print("old history preserved, unread 1 to 0, both candidates verified",flush=True)
        finally:
            if CURRENT.read_text()!=before:
                activate(app,before)
        assert not validate(app,before)["isolated"]
        assert summary(db,"qianyanim")==saved
        sql(db,f"drop database {target}")
        STAGED.with_suffix(".verified").write_text(digest(STAGED))

def switch():
    from database import prepare,sql,summary
    with connect(3) as app,connect(2) as db:
        records=validate_staged(app)
        assert STAGED.with_suffix(".verified").read_text()==digest(STAGED)
        assert all(r["web"]==source(ROOT/"web/dist") for r in records)
        # Tests and their guides may grow after staging. Require the exact staged production inputs.
        staged_source=STORAGE/"tmp"/records[0]["build"]/"backend"
        assert source(staged_source)==records[0]["source"]
        assert source(ROOT/"backend/src/main",True)==source(staged_source/"src/main",True)
        assert digest(ROOT/"backend/pom.xml")==digest(staged_source/"pom.xml")
        saved=summary(db,"qianyanim")
        activate(app,records[0]["instance"])
        base=(ENV/"app-url").read_text().strip()+"/api/v2"
        old=ENV/"migration.dpapi"
        if old.exists():
            s=requests.Session()
            s.trust_env=False
            s.cookies.set("qy_session",win32crypt.CryptUnprotectData(old.read_bytes(),None,None,None,0)[1].decode())
            r=s.get(base+"/workspace",verify=str(ENV/"app.crt"),timeout=8)
            assert r.status_code==200 and r.json()["user"]["account"]=="alice"
            s.headers.update({"Origin":ORIGIN,"X-QY-Request":"1","X-QY-Session":r.json()["user"]["sessionId"]})
            assert s.delete(base+"/session",verify=str(ENV/"app.crt"),timeout=8).status_code==204
            old.unlink()
            print("old session preserved")
        for user in ("alice","charlie"):
            s,url=client(user)
            r=s.get(url,timeout=8)
            assert r.status_code==(403 if user=="charlie" else 200)
            if user=="alice":
                assert int(r.json()["highWatermark"])==int(sql(db,f"select last_seq from conversations where id='{ROOM}'"))
            assert s.delete(base+"/session",timeout=8).status_code==204
        print("history and denial verified",flush=True)
        activate(app,records[1]["instance"])
        assert summary(db,"qianyanim").split("|")[:3]==saved.split("|")[:3]
        assert summary(db,"qianyanim").split("|")[4:]==saved.split("|")[4:]
        (STAGED.parent/"builds.json").write_text(json.dumps(records,indent=2))
        print("both builds verified, demo history unchanged")

if __name__=="__main__":
    if sys.argv[1]=="Stage": build()
    elif sys.argv[1]=="Isolated": isolated()
    elif sys.argv[1]=="Activate": switch()
    else: raise ValueError("invalid mode")
