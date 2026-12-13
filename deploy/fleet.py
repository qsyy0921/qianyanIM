"""006 rehearsal controller. State, credentials and packages stay outside the checkout."""
import json
import secrets
import ssl
import time
import sys
import zipfile
from urllib.request import build_opener, HTTPSHandler, ProxyHandler, Request

from cluster import APP, ENV, ROOT, STORAGE, connect, run, upload, write_private
from runtime import config, ENGINE, digest, pack, stage
from release import checked, CURRENT, start, stop, validate
from build_services import TARGET
from services import PORTS, ROLES, COPY, TWIN, HOME, LIVE, allowed, keys, provision, sql, check_schema

STATE=HOME/'fleet.json'
CALLERS={'identity':ROLES[1:],'groups':ROLES[3:],'realtime':ROLES[:4]}

def definition(role,db,name):
    allowed(db)
    if role not in (*ROLES,'legacy') or db not in (COPY,TWIN,LIVE):
        raise ValueError('isolated service required')
    cfg=config(checked(name),False)
    cfg['mounts'][-1]['source']=f'../../secrets006/{db}/{role}'
    if role!='legacy':
        resources=cfg['linux']['resources']
        heavy=role=='messaging'
        resources['cpu']['quota']=40000 if heavy else 32000
        resources['memory']['limit']=(368 if heavy else 336)*1048576
        cfg['process']['args'][1:2]=['-XX:+UseSerialGC','-XX:TieredStopAtLevel=1',
            '-XX:ActiveProcessorCount=2','-Xms24m','-Xmx128m','-Xss512k']
    return cfg

def settings(app,role,db):
    path=f'secrets006/{db}/{role}'
    run(app,f'mkdir -p {path}; cp secrets/app.crt secrets/app.key secrets/db.crt {path}/')
    values=dict(line.split('=',1) for line in run(app,'cat secrets/application.properties').splitlines() if '=' in line)
    values['im.origin']='http://localhost:5174'
    values['spring.datasource.url']=values['spring.datasource.url'].replace('/qianyanim?',f'/{db}?')
    if '/'+db+'?' not in values['spring.datasource.url']: raise ValueError('database mismatch')
    if role!='legacy':
        auth=keys()
        values.update({'server.port':PORTS[role],'spring.datasource.username':'q6_'+role,
          'spring.datasource.password':auth[role],'spring.datasource.hikari.maximum-pool-size':5,
          'spring.datasource.hikari.minimum-idle':1,'im.peer.ca':'/secrets/app.crt'})
        for target,callers in CALLERS.items():
            if role in callers:
                values['im.peer.'+target]=f'https://{APP}:{PORTS[target]}'
                values['im.send.'+target]=auth['calls'][role+'-'+target]
            if target==role:
                for peer in callers: values['im.accept.'+peer]=auth['calls'][peer+'-'+target]
    write_private(app,path+'/application.properties',''.join(f'{k}={v}\n' for k,v in values.items()))

def bundle(app,role,db,fault=False,broken=False,candidate=None):
    name=f'qy001-006-{role}-'+secrets.token_hex(5)
    definition_json=definition(role,db,name)
    if broken:
        assert db==LIVE and role=='messaging'
        definition_json['process']['args'][-1]='/opt/missing-candidate.jar'
    base=HOME/'base'
    if not base.exists(): base.write_text(stage(app,pack('qy001-006-base-'+secrets.token_hex(4))))
    shared=checked(base.read_text())
    directory=STORAGE/'releases'/name
    directory.mkdir(parents=True)
    local=directory/'config.json'
    local.write_text(json.dumps(definition_json))
    jar=HOME/'baseline/app005.jar' if role=='legacy' else TARGET/f'qianyan-{role}.jar'
    if candidate is not None:
        assert db==COPY and role in ROLES and candidate.name==jar.name
        jar=candidate
    if fault:
        import shutil
        assert db==LIVE and role=='messaging'
        classes=list((ROOT/'backend/target/test-classes/im/qianyan').glob('FaultDataSource*.class'))
        assert classes
        jar=shutil.copyfile(jar,directory/'fault.jar')
        with zipfile.ZipFile(jar,'a') as z:
            for f in classes: z.write(f,'BOOT-INF/classes/im/qianyan/'+f.name)
    remote='releases/'+name
    run(app,f'mkdir {remote}; cp -al releases/{shared}/rootfs {remote}/rootfs; test ! -e {remote}/rootfs/opt/app.jar')
    hashes={p:upload(app,f,remote+'/'+p) for p,f in [('rootfs/opt/app.jar',jar),('config.json',local)]}
    (directory/'006.json').write_text(json.dumps(dict(role=role,db=db,hashes=hashes,fault=fault)))
    settings(app,role,db)
    return name

def manifest(name):
    if not checked(name).startswith('qy001-006-'): raise ValueError('not a service')
    return json.loads((STORAGE/'releases'/name/'006.json').read_text())

def launch(app,name,db,role):
    info=manifest(name)
    if info['db']!=db or info['role']!=role: raise ValueError('scope mismatch')
    hashes=info['hashes']
    check=''.join(hashes[k]+'  '+k+'\n' for k in ('config.json','rootfs/opt/app.jar'))
    run(app,f'cd releases/{name}; sha256sum -c -',check.encode())
    run(app,f'umask 022\n{ENGINE} run --detach --bundle releases/{name} {name} </dev/null >>logs/{name}.log 2>&1',admin=True)

def client(app):
    token=run(app,"sed -n 's/^im.metrics-token=//p' secrets/application.properties")
    http=build_opener(ProxyHandler({}),HTTPSHandler(context=ssl.create_default_context(cafile=str(ENV/'app.crt'))))
    def get(role,url):
        req=Request(f'https://{APP}:{PORTS.get(role,18443)}/actuator/'+url,headers={'Authorization':'Bearer '+token})
        with http.open(req,timeout=2) as response: return response.read().decode()
    return get

def probe_auth(entries):
    """Exercise the real login lookup, including a cold peer connection, without a valid credential."""
    import requests
    paths={'identity':'/api/v2/session','social':'/api/v2/workspace',
           'groups':'/api/v4/groups','inbox':'/api/v5/workspace',
           'messaging':'/api/v2/conversations/50000000-0000-4000-8000-000000000001/messages',
           'realtime':'/ws/v2'}
    with requests.Session() as http:
        http.trust_env=False
        http.verify=str(ENV/'app.crt')
        for role in entries:
            if role=='legacy': continue
            headers={'Origin':'http://localhost:5174','X-QY-Request':'1',
                     'Cookie':'qy_session='+secrets.token_hex(32)}
            if role=='realtime':
                import base64
                headers.update({'Connection':'Upgrade','Upgrade':'websocket','Sec-WebSocket-Version':'13',
                    'Sec-WebSocket-Key':base64.b64encode(secrets.token_bytes(16)).decode()})
            for i in range(4):
                result=http.request('POST' if role=='groups' else 'GET',
                    f'https://{APP}:{PORTS[role]}'+paths[role],headers=headers,
                    json={} if role=='groups' else None,timeout=5)
                if result.status_code==401: break
                if result.status_code!=503 or i==3:
                    raise RuntimeError(f'{role} denial probe failed: {result.status_code}')
                print('authorization path still warming',role,flush=True)
                time.sleep(.4)

def ready(app,entries):
    before=time.monotonic()
    pending=dict(entries)
    get=client(app)
    while time.monotonic()-before<75:
        for role in list(pending):
            try:
                if json.loads(get(role,'health'))['status']=='UP': del pending[role]
            except OSError: pass
        if not pending:
            probe_auth(entries)
            return
        if time.monotonic()-before>6:
            for name in pending.values():
                if '"stopped"' in run(app,f'{ENGINE} state {checked(name)}',admin=True):
                    raise RuntimeError('stopped '+name)
        time.sleep(.55)
    raise RuntimeError('readiness failed for '+','.join(pending))

def monitor(db,split,legacy=False):
    if split:
        run(db,'test -e telemetry/previous006.yml || cp telemetry/prometheus.yml telemetry/previous006.yml')
        template=(ROOT/'deploy/metrics/prometheus.yml').read_text()
        write_private(db,'telemetry/prometheus.yml',template.replace("'APP_ENDPOINT'",','.join(f"'{APP}:{p}'" for p in ([18443] if legacy else PORTS.values()))))
    else:
        run(db,'if test -e telemetry/previous006.yml; then mv telemetry/previous006.yml telemetry/prometheus.yml; fi')
    run(db,'cd telemetry; bin/promtool check config prometheus.yml; systemctl --user restart qianyanim-001-metrics.service')

def fence(db,target,legacy):
    allowed(target)
    check_schema(db,target)
    if sql(db,f"select count(*) from pg_stat_activity where datname='{target}' and pid<>pg_backend_pid() and backend_type='client backend'",target)!='0':
        raise RuntimeError('drain writers first')
    roles=','.join('q6_'+r for r in ROLES)
    enable='disable' if legacy else 'enable'
    if legacy:
        if target not in (COPY,TWIN): raise ValueError('legacy only on copy')
        line=f"hostssl {target} im_app {APP}/32 scram-sha-256"
        run(db,f"grep -Fxq '{line}' data/pg_hba.conf || echo '{line}' >> data/pg_hba.conf")
        sql(db,'select pg_reload_conf()')
    before,after=(roles,'im_app') if legacy else ('im_app',roles)
    sql(db,f"""begin;
        revoke connect on database {target} from {before};
        alter table direct_pairs {enable} trigger q6_init;
        alter table relationships {enable} trigger q6_reset;
        alter table group_members {enable} trigger q6_rejoin;
        grant connect on database {target} to {after};
        commit;""",target)
    for role in ('im_app',*roles.split(',')):
        assert sql(db,f"select has_database_privilege('{role}','{target}','connect')",target)==('t' if role in after.split(',') else 'f')

def read():
    state=json.loads(STATE.read_text())
    if state['db'] not in (COPY,TWIN,LIVE) or checked(state['original'])!=CURRENT.read_text():
        raise RuntimeError('unexpected release')
    return state

def save(s):
    tmp=STATE.with_suffix('.part')
    tmp.write_text(json.dumps(s))
    tmp.replace(STATE)

def halt(app,s):
    for name in s['running'].values():
        manifest(name)
        stop(app,name,True)
    s['running']={}
    save(s)

def deploy(app,db,s,legacy=False):
    halt(app,s)
    target=s['db']
    fence(db,target,legacy)
    monitor(db,True,legacy)
    entries={r:s['bundles'][r] for r in (['legacy'] if legacy else ROLES)}
    s['running']=entries
    save(s)
    for role,name in entries.items(): launch(app,name,target,role)
    ready(app,entries)
    print('ready',list(entries),flush=True)

def begin(app,db,target,fault=False,legacy=False):
    if STATE.exists(): raise ValueError('rehearsal in progress')
    if target not in (LIVE,COPY,TWIN) or target==TWIN and not legacy: raise ValueError('isolation required')
    original=checked(CURRENT.read_text())
    if validate(app,original)['isolated']: raise RuntimeError('restore normal demo first')
    check_schema(db,target)
    if target in (COPY,TWIN):
        original_jar=STORAGE/'releases'/original/'manifest.json'
        if digest(HOME/'baseline/app005.jar')!=json.loads(original_jar.read_text())['jar']:
            raise ValueError('005 baseline mismatch')
    roles=['legacy'] if target==TWIN else (*ROLES,'legacy') if target==COPY else ROLES
    bundles={r:bundle(app,r,target,fault and r=='messaging') for r in roles}
    s=dict(original=original,db=target,bundles=bundles,running={})
    save(s)
    try:
        stop(app,original)
        deploy(app,db,s,legacy)
    except BaseException:
        restore(app,db)
        raise
    return s

def restore(app,db):
    if not STATE.exists(): return
    s=read()
    halt(app,s)
    monitor(db,False)
    if not run(app,f"{ENGINE} state {s['original']} 2>/dev/null || true",admin=True):
        start(app,s['original'])
    ready(app,{'legacy':s['original']})
    STATE.unlink()

def switch(app,s,role,new):
    old=s['running'].get(role)
    if old:
        manifest(old)
        stop(app,old,True)
        del s['running'][role]
        save(s)
    if new:
        s['running'][role]=new
        save(s)
        try:
            launch(app,new,s['db'],role)
            ready(app,{role:new})
        except BaseException:
            # Try the prior release at most once. A failed fallback remains recorded for restore().
            stop(app,new,True)
            del s['running'][role]
            save(s)
            if old and old!=new:
                s['running'][role]=old
                save(s)
                launch(app,old,s['db'],role)
                ready(app,{role:old})
            raise

if __name__=='__main__':
    with connect(2) as db,connect(3) as app:
        mode=sys.argv[1]
        if mode=='begin': begin(app,db,COPY,legacy='legacy' in sys.argv)
        elif mode=='restore': restore(app,db)
        elif mode in ['legacy','split']: deploy(app,db,read(),mode=='legacy')
        else: raise ValueError(mode)
