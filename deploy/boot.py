"""Pin the verified 005 demonstration container to its own systemd service."""
import hashlib
import json
import shlex
import sys
from cluster import STORAGE, connect, run
from release import CURRENT, boot_unit, checked, start, stop, validate
from runtime import ENGINE, config


def unit_text(name, bundle):
    if not boot_unit(name):
        raise ValueError("Expected a normal demo instance")
    return f"""[Unit]
Description=qianyanIM demo OCI container {name}
Wants=network-online.target
After=network-online.target
StartLimitIntervalSec=0

[Service]
Type=exec
WorkingDirectory={bundle}
UMask=0022
ExecStartPre=/usr/bin/sha256sum --check --status SHA256SUMS
ExecStart={ENGINE} run --bundle {bundle} {name}
ExecStop=-{ENGINE} kill {name} TERM
ExecStopPost=-{ENGINE} delete --force {name}
Restart=always
RestartSec=10s
TimeoutStopSec=35s
KillMode=mixed
StandardOutput=journal
StandardError=journal

[Install]
WantedBy=multi-user.target
"""


def install(app):
    if (STORAGE/'evidence/006/fleet.json').exists():
        raise RuntimeError("A service rehearsal is in progress")
    name=checked(CURRENT.read_text())
    service=boot_unit(name)
    manifest=validate(app,name)
    if not service or manifest['isolated'] or (manifest['schema'],manifest['authorization'])!=(7,5):
        raise ValueError('Expected a verified 005 demonstration package')
    if run(app,f'{ENGINE} list -q',admin=True)!=name:
        raise RuntimeError('Expected the live demo only')
    unit='/etc/systemd/system/'+service
    bundle='/opt/qianyanim-001/autostart/'+name
    if run(app,f'test ! -e {unit} || echo exists'):
        raise RuntimeError('Already installed, use release.py restart')
    # Do not boot a privileged runtime from a writable checkout or an unverified spec.
    spec=config(name,False)
    if json.loads(run(app,f'cat releases/{name}/config.json'))!=spec:
        raise RuntimeError('Unexpected container layout')
    spec['mounts'][-1]['source']=run(app,'realpath -e secrets')
    content=json.dumps(spec,sort_keys=True)
    checks=hashlib.sha256(content.encode()).hexdigest()+'  config.json\n'+manifest['jar']+'  rootfs/opt/app.jar\n'
    # Keep the existing credentials mount. Only the release files are copied.
    run(app,f"""
set -eu
umask 077
install -d -m 0700 /opt/qianyanim-001/autostart
test ! -e {unit}
mkdir {bundle}
cp -a --reflink=auto releases/{name}/rootfs {bundle}/rootfs
cd {bundle}
test -d rootfs && test ! -L rootfs
printf %s {shlex.quote(content)} >config.json
printf %s {shlex.quote(checks)} >SHA256SUMS
sha256sum --check --status SHA256SUMS
printf %s {shlex.quote(unit_text(name,bundle))} >{service}
systemd-analyze verify --recursive-errors=no ./{service}
install -m 0644 {service} {unit}
""",admin=True)
    try:
        stop(app,name)
        start(app,name)
    except Exception:
        # Remove this supervisor from the startup path before returning to manual control.
        run(app,f"""systemctl disable --now {service}
cmp -s {unit} {bundle}/{service}
mv {unit} {bundle}/failed.service
systemctl daemon-reload""",admin=True)
        stop(app,name,True)
        start(app,name)
        raise


if __name__=='__main__':
    if sys.argv[1:]!=['install']:
        raise SystemExit('Usage: python deploy/boot.py install')
    with connect(3) as app:
        install(app)
