"""Run with project Python on Windows. Only COPY and its synthetic comparison twin may be written."""
import hashlib
import json
import math
import re
import secrets
import ssl
import sys
import time
import uuid
import requests
from websockets.sync.client import connect as socket
from cluster import APP, ENV, ROOT, connect, run
from database import accounts, sql, ROOM, ensure_db, summary, backup, restore
from runtime import ENGINE, allow_load, inspect
import fleet
from build_services import build
from services import HOME, PORTS, ROLES, COPY, TWIN, provision

ORIGIN='http://localhost:5174'
PATH='/api/v2/conversations/'+ROOM+'/messages'
TABLES={'identity':'accounts sessions','social':'relationships friend_requests social_operations',
    'groups':'chat_groups group_invitations group_operations group_members',
    'messaging':'conversations messages outbox participants direct_pairs',
    'inbox':'read_baselines participant_read_state personal_views','realtime':''}
TLS=ssl.create_default_context(cafile=str(ENV/'app.crt'))

class User:
    def __init__(self,name):
        self.session=requests.Session()
        self.session.trust_env=False
        self.session.verify=str(ENV/'app.crt')
        self.session.headers.update({'Origin':ORIGIN,'X-QY-Request':'1'})
        self.split=False
        self.account=name
        self.sid=self.call('identity','/api/v2/session',{'username':name,'password':accounts()[name]},method='POST')['sessionId']
        self.session.headers['X-QY-Session']=self.sid

    def call(self,role,path,data=None,status=200,method='GET'):
        port=PORTS[role] if self.split else 18443
        r=self.session.request(method,f'https://{APP}:{port}'+path,json=data,timeout=6)
        if r.status_code!=status:
            raise RuntimeError(f'{role} expected {status}, got {r.status_code}')
        return r.json() if r.content else None

    def listen(self):
        port=PORTS['realtime'] if self.split else 18443
        s=socket(f'wss://{APP}:{port}/ws/v2?room={ROOM}&session={self.sid}',origin=ORIGIN,ssl=TLS,
            additional_headers={'Cookie':'qy_session='+self.session.cookies['qy_session']},proxy=None,close_timeout=2)
        assert s.recv(timeout=5)=='ready'
        return s

    def history(self,after=0):
        return self.call('messaging',PATH+f'?after={after}&limit=50')

def check(users,split,expected):
    a,b,c=users
    for x in users:
        x.split=split
        assert x.call('identity','/api/v2/session')['sessionId']==x.sid
    assert c.call('messaging',PATH,status=403)['code']
    assert not c.call('inbox','/api/v5/workspace')['rooms']
    for x in [a,b]:
        assert ROOM in [r['id'] for r in x.call('social','/api/v2/workspace')['rooms']]
        assert ROOM in [r['id'] for r in x.call('inbox','/api/v5/workspace')['rooms']]
        if expected:
            found=x.history(int(expected[0]['seq'])-1)['items']
            assert [m['messageId'] for m in found]==[m['messageId'] for m in expected]

def sample(app,db,s):
    target=s['db']
    seats=s['running']
    data={}
    for role,name in seats.items():
        fleet.manifest(name)
        v=run(app,'cd /sys/fs/cgroup/qianyanim-001/'+name+
              "; head -1 cpu.stat; cat memory.current memory.peak cpu.max memory.max").split()
        limits=fleet.definition(role,target,name)['linux']['resources']
        assert list(map(int,v[4:]))==[limits['cpu']['quota'],100000,limits['memory']['limit']]
        data[role]=dict(cpu=int(v[1]),memory=int(v[2]),peak=int(v[3]),sockets={},storage=0)
    # Kernel TCP counters for the server endpoint only. Do not count both ends of a peer call.
    ports={PORTS.get(r,18443):r for r in seats}
    stat=run(app,"ss -tnHi '( "+' or '.join('sport = :'+str(p) for p in ports)+" )'")
    for row in stat.split('ESTAB')[1:]:
        fields=row.split()
        role=ports[int(fields[2].split(':')[-1])]
        data[role]['sockets'][fields[3]]=sum(int(n) for n in re.findall(r'bytes_(?:sent|received):(\d+)',row))
    storage=json.loads(sql(db,"""select json_object_agg(tablename,pg_total_relation_size(('im.'||tablename)::regclass))
              from pg_tables where schemaname='im'""",target))
    for owner,tables in TABLES.items():
        data[owner if owner in seats else 'legacy']['storage']+=sum(storage[t] for t in tables.split())
    return data

def inventory(db,target):
    result={}
    for role,group in TABLES.items():
        for t in group.split():
            # Outbox delivery status and lease retries are independent of message identity.
            expr='message_id::text' if t=='outbox' else 'row_to_json(x)::text'
            result[t]=sql(db,f"select count(*),md5(string_agg(h,'' order by h)) from (select md5({expr}) h from {t} x) q",target)
    return result

def pids(app):
    return {s['id']:s['pid'] for s in json.loads(run(app,ENGINE+' list --format json',admin=True)) if s['status']=='running'}

def timed(start):
    return round((time.perf_counter()-start)*1000,2)

def stats(values):
    return {str(p):sorted(values)[math.ceil(len(values)*p/100)-1] for p in [50,95,99]}

def traffic(app,db,s,users,tag):
    a,b,c=users
    sent=[]
    beforeId=int(b.history()['highWatermark'])
    cursor=beforeId
    def exchange(i,listener):
        nonlocal cursor
        text=tag+'-'+str(i).zfill(4)+'x'*19
        assert len(text.encode())==32
        client=str(uuid.uuid4())
        start=time.perf_counter()
        m=a.call('messaging',PATH+'/'+client,{'text':text,'friendEpoch':'1'},201,'PUT')
        ack=timed(start)
        assert int(m['seq'])==cursor+1
        frame=json.loads(listener.recv(timeout=10))
        assert frame==dict(id=ROOM,seq=m['seq'])
        received=b.history(cursor)['items']
        assert len(received)==1 and received[0]['messageId']==m['messageId'] and received[0]['text']==text
        cursor+=1
        sent.append(m)
        return ack,timed(start)
    connections=[]
    for _ in range(3):
        t=time.perf_counter()
        with b.listen(): connections.append(timed(t))
    times=[]
    with b.listen() as listener:
        for i in range(2): exchange(i,listener)
        for user in [a,b]: user.call('inbox','/api/v5/workspace')
        health=inspect()
        if not allow_load(health,0,30): raise RuntimeError('load guard')
        before=sample(app,db,s)
        t=time.perf_counter()
        for i in range(2,32):
            if not allow_load(health,i-2,30): raise RuntimeError('load guard')
            times.append(exchange(i,listener))
            if i%5==1:
                a.call('social','/api/v2/workspace')
                b.call('inbox','/api/v5/workspace')
            if i==16: health=inspect()
        duration=timed(t)
        after=sample(app,db,s)
    assert len({m['messageId'] for m in sent})==32
    data={}
    for role,values in after.items():
        old=before[role]
        transferred=sum(max(n-old['sockets'].get(k,0),0) for k,n in values['sockets'].items())
        data[role]=dict(cpuUs=values['cpu']-old['cpu'],tcpBytes=transferred,
          storageBytes=values['storage']-old['storage'],peak=values['peak'],rssGroup=values['memory'])
    role='realtime' if a.split else 'legacy'
    t=time.perf_counter()
    fleet.switch(app,s,role,s['running'][role])
    with b.listen():
        assert b.history(cursor-1)['items'][0]['messageId']==sent[-1]['messageId']
    restored=timed(t)
    assert sql(db,"select count(*) from outbox where sent_at is null",s['db'])=='0'
    return sent,dict(connected=1,writes=30,received=30,seconds=duration/1000,connectionsMs=connections,
        ackMs=stats([a for a,b in times]),deliveredMs=stats([b for a,b in times]),cost=data,recoveryMs=restored)

def mark(key,value):
    report[key]=value
    file.write_text(json.dumps(report,indent=2))
    print(key,flush=True)

def deploy_check(app,db,s,users,expected,legacy,label):
    fleet.halt(app,s)
    baseline=inventory(db,COPY)
    start=time.perf_counter()
    fleet.deploy(app,db,s,legacy)
    check(users,not legacy,expected)
    assert baseline==inventory(db,COPY)
    mark(label,dict(elapsed=timed(start),preserved=len(expected),counts={k:int(v.split('|')[0]) for k,v in baseline.items()}))

def publish(app,db,s,users,sent):
    from tempfile import TemporaryDirectory
    for role in ROLES:
        original=s['running'][role]
        with TemporaryDirectory(dir=HOME) as dest:
            from pathlib import Path
            jar=build(role,out=Path(dest),revision='candidate-'+secrets.token_hex(3))
            new=fleet.bundle(app,role,COPY,candidate=jar)
        old_hash,new_hash=[fleet.manifest(n)['hashes']['rootfs/opt/app.jar'] for n in (original,new)]
        assert old_hash!=new_hash
        result={'original':old_hash,'candidate':new_hash}
        for op,name in [('publish',new),('rollback',original)]:
            before=pids(app)
            current=s['running'][role]
            start=time.perf_counter()
            fleet.switch(app,s,role,name)
            after=pids(app)
            assert before.pop(current)!=after.pop(name) and before==after and len(after)==5
            check(users,True,sent)
            with users[0].listen(): pass
            result[op]=timed(start)
        mark('cycle-'+role,result)

def run_trial(app,db):
    if not sql(db,f"select 1 from pg_database where datname='{COPY}'"):
        saved=summary(db,'qianyanim')
        restore(db,backup(db),COPY)
        if saved!=summary(db,COPY): raise RuntimeError('restore mismatch')
    provision(db,COPY)
    # Snapshot a disposable comparison twin before either trial adds a login or a message.
    if sql(db,f"select 1 from pg_database where datname='{TWIN}'"):
        if sql(db,f"select shobj_description(oid,'pg_database') from pg_database where datname='{TWIN}'")!='006 disposable cost twin':
            raise RuntimeError('unmanaged comparison database')
        sql(db,'drop database '+TWIN)
    sql(db,f"create database {TWIN} template {COPY}")
    sql(db,f"comment on database {TWIN} is '006 disposable cost twin'")
    ensure_db(db,TWIN)
    provision(db,TWIN)
    assert inventory(db,TWIN)==inventory(db,COPY)
    count=sql(db,'select count(*) from messages',COPY)
    mark('initial',dict(messages=int(count),matching=True))
    names=['alice','bob','charlie']
    s=fleet.begin(app,db,TWIN,legacy=True)
    users=[User(n) for n in names]
    check(users,False,[])
    sent,metrics=traffic(app,db,s,users,tag)
    mark('005',metrics)
    fleet.restore(app,db)
    s=fleet.begin(app,db,COPY,legacy=True)
    users=[User(n) for n in names]
    check(users,False,[])
    deploy_check(app,db,s,users,[],False,'upgrade')
    sent,metrics=traffic(app,db,s,users,tag)
    mark('006',metrics)
    check(users,True,sent)
    deploy_check(app,db,s,users,sent,True,'fallback')
    deploy_check(app,db,s,users,sent,False,'reupgrade')
    publish(app,db,s,users,sent)
    content=run(app,'cat logs/qy001-006-*.log')
    assert not any(x in content for x in [tag,*accounts().values(),*(u.session.cookies['qy_session'] for u in users)])
    mark('complete',dict(leaks=0,matching=len(sent)))

if __name__=='__main__':
    if fleet.STATE.exists(): raise RuntimeError('another trial in progress')
    baseline=HOME/'baseline/app005.jar'
    if not baseline.is_file(): raise RuntimeError('archive the verified 005 JAR before migration')
    tag=secrets.token_hex(4)
    file=HOME/('compare-'+tag+'.json')
    report={}
    with connect(2) as db,connect(3) as app:
        try: run_trial(app,db)
        finally: fleet.restore(app,db)
    mark('restored',True)
