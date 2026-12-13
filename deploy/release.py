"""Release compiled artifacts, certificates and configuration to the two dedicated runtimes."""
import datetime
import ipaddress
import json
import os
import re
import secrets
import shutil
import subprocess
import sys
import time

from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import rsa
from cryptography.x509.oid import NameOID
from cluster import APP, DATA, ENV, PG, ROOT, STORAGE, connect, run, upload, write_private
from runtime import ENGINE, inspect, pack, stage, prepare_runtime

JAR = "qianyan-0.1.0.jar"
CURRENT = STORAGE / "current"
ORIGIN = "http://localhost:5173"
PORT = 18443

def setup(app,db):
    cert_path=ENV/"app.crt"
    with app.open_sftp() as sftp:
        from cluster import REMOTE
        sftp.chdir(REMOTE)
        if not cert_path.exists():
            private=rsa.generate_private_key(public_exponent=65537,key_size=2048)
            subject=x509.Name([x509.NameAttribute(NameOID.COMMON_NAME,"qy001-app")])
            now=datetime.datetime.now(datetime.timezone.utc)
            cert=(x509.CertificateBuilder().subject_name(subject).issuer_name(subject)
                  .serial_number(x509.random_serial_number()).public_key(private.public_key())
                  .not_valid_before(now-datetime.timedelta(days=1)).not_valid_after(now+datetime.timedelta(days=365))
                  .add_extension(x509.SubjectAlternativeName([x509.IPAddress(ipaddress.ip_address(APP))]),False)
                  .sign(private,hashes.SHA256()))
            write_private(app,"secrets/app.key",private.private_bytes(serialization.Encoding.PEM,
                          serialization.PrivateFormat.PKCS8,serialization.NoEncryption()))
            cert_path.write_bytes(cert.public_bytes(serialization.Encoding.PEM))
        password=sftp.open("secrets/db-password").read().decode().strip()
    token=secrets.token_urlsafe(36)
    limit_secret=secrets.token_urlsafe(48)
    if run(app,"test ! -f secrets/application.properties || echo exists"):
        for line in run(app,"cat secrets/application.properties").splitlines():
            if line.startswith("im.limit-secret="):
                limit_secret=line.split("=",1)[1]
    upload(app,cert_path,"secrets/app.crt")
    write_private(app,"secrets/application.properties",f"""server.address={APP}
server.port={PORT}
server.ssl.enabled=true
server.ssl.certificate=file:/secrets/app.crt
server.ssl.certificate-private-key=file:/secrets/app.key
im.origin={ORIGIN}
im.metrics-token={token}
im.limit-secret={limit_secret}
im.registration=true
spring.datasource.url=jdbc:postgresql://{DATA}:15432/qianyanim?sslmode=verify-full&sslrootcert=/secrets/db.crt&connectTimeout=4&socketTimeout=8
spring.datasource.username=im_app
spring.datasource.password={password}
""")
    upload(db,cert_path,"telemetry/app.crt")
    write_private(db,"telemetry/token",token)
    template=(ROOT/"deploy/metrics/prometheus.yml").read_text(encoding="utf8")
    write_private(db,"telemetry/prometheus.yml",template.replace("APP_ENDPOINT",f"{APP}:{PORT}"))
    run(db,"cd telemetry\nbin/promtool check config prometheus.yml\nsystemctl --user restart qianyanim-001-metrics.service")
    (ENV/"app-url").write_text(f"https://{APP}:{PORT}")

def checked(name):
    if not re.fullmatch(r"qy001-[a-z0-9-]+",name):
        raise ValueError("Unrecognized instance")
    return name

def boot_unit(name):
    """Only normal demo releases can have a pinned container supervisor."""
    if re.fullmatch(r"qy001-[0-9a-f]{10}",checked(name)):
        return f"qianyanim-001-{name}.service"
    return None

def stop(app,name,abrupt=False):
    unit=boot_unit(name)
    # A planned outage (including 006) must survive a reboot without a second writer.
    pause=f"""
if test -f /etc/systemd/system/{unit}; then
  systemctl disable --now {unit}
fi
""" if unit else ""
    run(app,pause+f"""
if {ENGINE} state {name} >/dev/null 2>&1
then
  {ENGINE} kill {name} {'KILL' if abrupt else 'TERM'} || true
  for i in $(seq 1 25)
  do
    if {ENGINE} state {name} | grep -q '"stopped"'
    then break
    fi
    sleep 0.4
  done
  {ENGINE} delete {name}
fi
""",admin=True)

STAGED=STORAGE/"evidence/staged005.json"

def compatible(manifest,floor,actual):
    if (floor not in ("4|2","5|3","6|4","7|5") or floor!=f"{manifest.get('schema')}|{manifest.get('authorization')}"
            or not manifest.get("jar") or not manifest.get("config")
            or [manifest["jar"],manifest["config"]]!=actual):
        raise RuntimeError("Incompatible release or artifact digest")

def validate(app,name,staging=False):
    checked(name)
    manifest=json.loads((STORAGE/"releases"/name/"manifest.json").read_text())
    floor="7|5"
    if not staging:
        from database import sql,verify_revisions
        with connect(2) as db:
            if manifest.get("isolated") and manifest.get("schema")!=7:
                raise RuntimeError("Incompatible isolated release")
            target="qianyanim_e2e005" if manifest.get("isolated") else "qianyanim"
            floor=sql(db,"select (select count(*) from revisions),minimum from release_policy",target)
            if floor in ("4|2","5|3","6|4","7|5"):
                verify_revisions(db,target,int(floor.split("|")[0]))
    actual=run(app,f"cd releases/{name}; sha256sum rootfs/opt/app.jar config.json")
    compatible(manifest,floor,[line.split()[0] for line in actual.splitlines()])
    return manifest

def validate_staged(app):
    records=json.loads(STAGED.read_text())
    if len({r["instance"] for r in records})!=2 or len({r["manifest"]["jar"] for r in records})!=1:
        raise RuntimeError("expected two matching candidates")
    for r in records:
        if validate(app,r["instance"],staging=True)!=r["manifest"] or r["manifest"]["isolated"]:
            raise RuntimeError("candidate changed")
    return records

def start(app,name):
    manifest=validate(app,name)
    unit=boot_unit(name)
    launch=f"""
umask 022
{ENGINE} run --detach --bundle releases/{name} {name} </dev/null >>logs/{name}.log 2>&1
"""
    if unit and manifest and not manifest.get('isolated'):
        launch=f"""
if test -f /etc/systemd/system/{unit}; then
  systemctl enable --now {unit}
else
  {launch}
fi
"""
    run(app,launch,admin=True)
    for attempt in range(35):
        if attempt in (2,10,25) and '"stopped"' in run(app,f"{ENGINE} state {name}",admin=True):
            break
        code=run(app,f"curl --cacert secrets/app.crt -s --max-time 2 -o /dev/null -w '%{{http_code}}' https://{APP}:{PORT}/api/v2/session || true")
        if code=="401":
            CURRENT.write_text(name)
            print("Ready:",name,flush=True)
            return
        time.sleep(1)
    raise RuntimeError("Readiness failed for "+name)

def activate(app,name,*,fallback=None):
    validate(app,name)
    previous=CURRENT.read_text() if CURRENT.exists() else None
    if previous:
        stop(app,previous)
    try:
        start(app,name)
    except Exception:
        stop(app,name,True)
        recovery=fallback or previous
        if recovery and recovery!=name:
            start(app,recovery)
        raise

def deploy(app,jar):
    name="qy001-"+secrets.token_hex(5)
    archive=pack(name,jar)
    stage(app,archive)
    activate(app,name)
    return name

def build_local():
    name=secrets.token_hex(5)
    work=STORAGE/"tmp"/name
    work.mkdir(parents=True)
    shutil.copytree(ROOT/"backend",work/"backend",ignore=shutil.ignore_patterns("target"))
    command=[str(ENV/"apache-maven-3.9.16/bin/mvn.cmd"),"-B","-ntp","-f","backend/pom.xml",
             "-Dmaven.repo.local="+str(work/"repo"),"-DskipTests","clean","package"]
    with (work/"build.log").open("wb") as log:
        env=dict(os.environ,TEMP=str(work),TMP=str(work),
                 MAVEN_OPTS=f"-Duser.home={work} -Djava.io.tmpdir={work} -Dfile.encoding=UTF-8")
        subprocess.run(command,cwd=work,stdout=log,stderr=subprocess.STDOUT,check=True,env=env)
    if not any((work/"repo").rglob("*.jar")):
        raise RuntimeError("Empty build cache")
    return work/"backend/target"/JAR

def message_count(db):
    return int(run(db,PG+"""psql -XAt -d qianyanim -c 'select count(*) from im.messages'"""))

if __name__=="__main__":
    mode=sys.argv[1]
    print(inspect(),flush=True)
    if mode=="build":
        print(build_local())
        sys.exit()
    with connect(3) as app,connect(2) as db:
        prepare_runtime(app)
        if mode=="setup":
            setup(app,db)
        elif mode=="restart":
            name=checked(CURRENT.read_text())
            validate(app,name)
            stop(app,name,True)
            start(app,name)
        elif mode=="switch":
            activate(app,checked(sys.argv[2]))
        elif mode=="deploy":
            deploy(app,ROOT/"backend/target"/JAR)
        else:
            raise ValueError(mode)
