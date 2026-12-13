"""Assemble an OCI runtime bundle on the Windows build drive and run only that bundle."""
import hashlib
import json
import re
import sys
import time
import tarfile
from pathlib import Path

from cluster import CACHE, STORAGE, baseline, connect, run, upload

UBUNTU = "ubuntu-base-26.04-base-amd64.tar.gz"
BASE_SHA = "046fcabb7f16f45a80ae11824664f2a07e01386c6fb1ed9dc1e225a66a6553a2"
RUNC = "runc_1.4.0-0ubuntu1_amd64.deb"
RUN_SHA = "7282e0d92acb54eefb57f84849ab8b0102fdc5a64459a95194101718b283ceff"
ENGINE = "/opt/qianyanim-001/bin/runc --root /run/qianyanim-001"

def digest(path):
    with path.open("rb") as source:
        return hashlib.file_digest(source, "sha256").hexdigest()

def prepare_runtime(app):
    if run(app, "if test -x /opt/qianyanim-001/bin/runc; then echo ready; fi") == "ready":
        return
    path = CACHE / RUNC
    if digest(path) != RUN_SHA:
        raise ValueError("Unexpected Ubuntu runtime package")
    upload(app, path, "packages/runc.deb")
    run(app, f"""
umask 022
install -d -m 755 /opt/qianyanim-001/bin
work=$(mktemp -d /opt/qianyanim-001/import.XXXXXXXX)
cp packages/runc.deb "$work/runtime.deb"
echo "{RUN_SHA}  $work/runtime.deb" | sha256sum -c -
dpkg-deb -x "$work/runtime.deb" "$work/unpack"
install -m 755 "$work/unpack/usr/bin/runc" /opt/qianyanim-001/bin/runc
/opt/qianyanim-001/bin/runc --version
""", admin=True)

def config(name, probe):
    java = ["/opt/java/bin/java", "-XX:MaxRAMPercentage=55", "-Djava.io.tmpdir=/tmp"]
    args = ["-XshowSettings:system", "-version"] if probe else ["-jar", "/opt/app.jar"]
    caps = {key: [] for key in ["bounding", "effective", "permitted", "inheritable", "ambient"]}
    mounts = [
        dict(destination="/proc", type="proc", source="proc", options=["nosuid","noexec","nodev"]),
        dict(destination="/dev", type="tmpfs", source="tmpfs", options=["nosuid","mode=755","size=4096k"]),
        dict(destination="/tmp", type="tmpfs", source="tmpfs", options=["nosuid","nodev","mode=1777","size=128m"]),
        dict(destination="/sys", type="sysfs", source="sysfs", options=["ro","nosuid","nodev","noexec"]),
        dict(destination="/sys/fs/cgroup", type="cgroup", source="cgroup", options=["ro","nosuid","nodev","noexec"]),
    ]
    if not probe:
        mounts.append(dict(destination="/secrets", type="bind", source="../../secrets",
                           options=["bind","ro","nosuid","nodev","noexec"]))
    return {
        "ociVersion":"1.1.0", "root":{"path":"rootfs","readonly":True},
        "process":{"terminal":False, "user":{"uid":1000,"gid":1000}, "capabilities":caps,
                   "noNewPrivileges":True,"args":java+args,"cwd":"/opt",
                   "env":["PATH=/opt/java/bin:/usr/bin:/bin","LANG=C.UTF-8","INSTANCE_ID="+name,
                          "SPRING_CONFIG_ADDITIONAL_LOCATION=optional:file:/secrets/application.properties"]},
        "mounts":mounts,
        "linux":{"namespaces":[{"type":x} for x in ["pid","mount","uts","ipc","cgroup"]],
                 "cgroupsPath":"/qianyanim-001/"+name,
                 "resources":{"cpu":{"quota":200000,"period":100000},"memory":{"limit":2147483648},
                              "pids":{"limit":256},"devices":[{"allow":False,"access":"rwm"}]},
                 "maskedPaths":["/proc/kcore","/proc/keys","/proc/timer_list","/proc/sysrq-trigger"],
                 "readonlyPaths":["/proc/sys","/proc/irq","/proc/bus","/proc/fs"]}
    }

def pack(name, jar=None, *, isolated=False):
    if not re.fullmatch(r"qy001-[a-z0-9-]+",name):
        raise ValueError("Invalid project instance")
    directory = STORAGE / "releases" / name
    directory.mkdir(parents=True,exist_ok=False)
    java = next(CACHE.glob("OpenJDK25U-jre*tar.gz"))
    if digest(CACHE/UBUNTU)!=BASE_SHA or digest(java)!=json.loads((CACHE/"linux.json").read_text())[2]:
        raise ValueError("Base digest mismatch")
    spec = directory / "config.json"
    configuration=config(name,jar is None)
    if isolated:
        from cluster import DATA
        configuration["process"]["env"].append(
            f"SPRING_DATASOURCE_URL=jdbc:postgresql://{DATA}:15432/qianyanim_e2e005?sslmode=verify-full&sslrootcert=/secrets/db.crt&connectTimeout=4&socketTimeout=8")
    spec.write_text(json.dumps(configuration),encoding="utf8")
    archive = directory / "bundle.tar.gz"
    with tarfile.open(archive,"w:gz",compresslevel=1) as out:
        out.add(spec,"config.json")
        for path, prefix in [(CACHE/UBUNTU,"rootfs/"),(java,"rootfs/opt/java/")]:
            with tarfile.open(path,"r:gz") as source:
                for item in source:
                    if item.isdev():
                        continue
                    contents = source.extractfile(item) if item.isfile() else None
                    def mapped(raw):
                        tail = raw.partition("/")[2] if path==java else raw.removeprefix("./")
                        return prefix+tail
                    item.name = mapped(item.name)
                    if item.islnk():
                        item.linkname = mapped(item.linkname)
                    item.mode &= 0o777
                    out.addfile(item,contents)
        if jar:
            out.add(jar,"rootfs/opt/app.jar")
    manifest = {"base":BASE_SHA,"java":digest(java),"bundle":digest(archive),
                "jar":digest(jar) if jar else None,"config":digest(spec),"isolated":isolated}
    if jar:
        import zipfile
        if zipfile.is_zipfile(jar):
            with zipfile.ZipFile(jar) as z:
                if "BOOT-INF/classes/im/qianyan/PeerHttp.class" in z.namelist():
                    raise ValueError("006 requires build_services.py and fleet.py")
                if "BOOT-INF/classes/im/qianyan/social/DirectPolicy.class" not in z.namelist():
                    raise ValueError("missing v2 authorization")
                if "BOOT-INF/classes/im/qianyan/personal/PersonalApi.class" not in z.namelist():
                    raise ValueError("missing v5 personal contract")
                if not isolated and any("FaultDataSource" in n for n in z.namelist()):
                    raise ValueError("test code in production")
        elif not (isolated and name.startswith("qy001-rollback-")):
            raise ValueError("invalid jar")
        manifest.update(schema=7,authorization=5)
    (directory/"manifest.json").write_text(json.dumps(manifest,indent=2))
    return archive

def stage(app, archive):
    name = archive.parent.name
    if not re.fullmatch("qy001-[a-z0-9-]+",name):
        raise ValueError(name)
    run(app,f"mkdir releases/{name}")
    upload(app,archive,f"releases/{name}/bundle.tar.gz")
    run(app,f"cd releases/{name}\ntar -xzf bundle.tar.gz --no-same-owner")
    return name

def inspect():
    with connect(2) as db, connect(3) as app:
        return {"data":baseline(db),"app":baseline(app)}

def allow_load(health, sent, limit):
    return sent < limit and all(int(node["available"].rstrip("G"))>=20 and
                                node.get("healthy",True) for node in health.values())

def exercise_stop(before):
    from release import APP, PORT, CURRENT, checked
    name=checked(CURRENT.read_text())
    with connect(2) as db,connect(3) as app:
        limits=run(app,"cd /sys/fs/cgroup/qianyanim-001/"+name+"; cat cpu.max memory.max pids.max")
        services=run(db,"systemctl --user show qianyanim-001-pg.service qianyanim-001-metrics.service "
                        "-p CPUQuotaPerSecUSec -p MemoryMax -p ActiveState --value")
        assert limits.split()==["200000","100000","2147483648","256"]
        assert services.split()==["active","2s","2147483648","active","500ms","536870912"]
        sent=0
        stopped=None
        for _ in range(4):
            status={"data":baseline(db),"app":baseline(app)}
            assert all(status[k]["fingerprint"]==before[k]["fingerprint"] for k in status)
            if not allow_load(status,sent,1):
                if stopped is None:
                    stopped=(time.time(),sent)
                continue
            code=run(app,f"curl -s --cacert secrets/app.crt -o /dev/null -w '%{{http_code}}' https://{APP}:{PORT}/api/v2/session")
            assert code=="401"
            sent+=1
        assert stopped and sent==stopped[1]==1
        assert not allow_load({"app":dict(before["app"],healthy=False)},0,1)
        assert not allow_load({"data":dict(before["data"],available="19G")},0,1)
        print(dict(instance=name,limits=limits.splitlines(),services=services.split(),
                   stopped=stopped[0],sent=sent,after_stop=sent-stopped[1],unhealthy="stopped",low_disk="stopped"))

if __name__=="__main__":
    import secrets
    before = inspect()
    print(before)
    if sys.argv[1]=="probe":
        with connect(3) as app:
            prepare_runtime(app)
            name = stage(app,pack("qy001-probe-"+secrets.token_hex(4)))
            output=run(app,f"umask 022\n{ENGINE} run --bundle releases/{name} {name} 2>&1 || echo PROBE_FAILED",admin=True)
            print(output[:1000])
            if "PROBE_FAILED" in output or "Effective CPU Count: 2" not in output or "Memory Limit: 2.00G" not in output:
                raise RuntimeError("Quota verification failed")
    if sys.argv[1]=="stop-test":
        exercise_stop(before)
    after=inspect()
    print(after)
    for role in before:
        if after[role]["fingerprint"]!=before[role]["fingerprint"]:
            raise RuntimeError("Host baseline changed")
