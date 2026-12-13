"""Build a single Spring Boot service from its own sources and shared contracts only."""
import argparse
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import zipfile
from cluster import ROOT, ENV, STORAGE
from release import JAR
from runtime import digest
from services import ROLES

TARGET=STORAGE/'evidence/006/packages'
COMMON='Qianyan ApiErrors Access SessionGuard Grants DirectPolicy GroupPolicy RequestBoundary PeerHttp Events LoginView Limited'
OWNED={
    'identity':'IdentityChecks Registration SessionService Sessions Passwords SourceKey AttemptWindow RemoteEvents AccountName',
    'social':'RemoteGrants ContactProjection Contacts SocialApi AccountName AttemptWindow RemoteEvents',
    'groups':'RemoteGrants GroupApi GroupService AccountName RemoteEvents',
    'messaging':'RemoteGrants SendApi Recall RecallApi CommitService Message History Telemetry GroupMessages Outbox RemoteEvents PersonalService',
    'inbox':'RemoteGrants ContactProjection GroupViews GroupWorkspace PersonalApi PersonalService ReadingApi ReadingService ReceiptPreferences ReceiptView WorkspaceQuery',
    'realtime':'RemoteGrants SignalApi SocketConfig Subscriptions',
}

def components(role):
    return set((COMMON+' '+OWNED[role]).split())

def build(role,out=TARGET,revision='current'):
    if role not in ROLES or not revision.replace('-','').isalnum():
        raise ValueError('invalid service or revision')
    out.mkdir(exist_ok=True,parents=True)
    selected=components(role)
    backend=ROOT/'backend'
    (STORAGE/'tmp').mkdir(exist_ok=True,parents=True)
    with tempfile.TemporaryDirectory(prefix='build-'+role+'-',dir=STORAGE/'tmp') as tmp:
        folder=Path(tmp)
        shutil.copyfile(backend/'pom.xml',folder/'pom.xml')
        source=backend/'src/main/java'
        for file in source.rglob('*.java'):
            if file.stem not in selected: continue
            path=folder/file.relative_to(backend)
            path.parent.mkdir(exist_ok=True,parents=True)
            shutil.copyfile(file,path)
        props='src/main/resources/application.properties'
        (folder/props).parent.mkdir(exist_ok=True,parents=True)
        (folder/props).write_bytes((backend/props).read_bytes()+
            f"\nim.role={role}\nim.revision={revision}\nspring.application.name=qianyan-{role}\n".encode())
        subprocess.run([str(ENV/'apache-maven-3.9.16/bin/mvn.cmd'),'-B','-ntp','-q',
            '-Dmaven.test.skip=true','clean','package'],cwd=folder,check=True)
        built=folder/'target'/JAR
        with zipfile.ZipFile(built) as archive:
            found={Path(p).stem.split('$')[0] for p in archive.namelist()
                   if p.startswith('BOOT-INF/classes/im/') and p.endswith('.class')}
            if found!=selected: raise RuntimeError((role,found^selected))
        jar=out/f'qianyan-{role}.jar'
        os.replace(built,jar)
    print(role,digest(jar),flush=True)
    return jar

if __name__=='__main__':
    cli=argparse.ArgumentParser(description=__doc__)
    cli.add_argument('roles',nargs='*')
    cli.add_argument('--revision',default='current')
    cli.add_argument('--output',type=Path,default=TARGET)
    args=cli.parse_args()
    for role in args.roles or ROLES: build(role,out=args.output,revision=args.revision)
