"""Windows controller for the dedicated 001 environment. No source checkout on servers."""
import contextlib
import hashlib
import ipaddress
import json
import os
from pathlib import Path
import shlex

import paramiko
import win32crypt

ROOT = Path(__file__).resolve().parents[1]
LOCAL = Path(os.environ["LOCALAPPDATA"]) / "qianyanIM"
ENV = LOCAL / "dev-001"
STORAGE = Path("L:/qianyan/qianyanIM-runtime")
CACHE = STORAGE / "cache"
REMOTE = ".local/share/qianyanIM/dev-001"
CONFIG = json.loads((LOCAL / "hosts.json").read_text(encoding="utf-8-sig"))
NODES = {node["id"]: node for node in CONFIG["hosts"]}
DATA = str(ipaddress.IPv4Address(NODES[2]["host"]))
APP = str(ipaddress.IPv4Address(NODES[3]["host"]))
CLIENT = str(ipaddress.IPv4Address(NODES[1]["host"]))
PG = """
export LD_LIBRARY_PATH="$PWD/runtime/usr/lib/x86_64-linux-gnu"
export PATH="$PWD/runtime/usr/lib/postgresql/18/bin:$PATH"
export PGHOST="$PWD/run" PGPORT=15432 PGDATABASE=postgres
"""

def secret():
    blob = bytes.fromhex((LOCAL / "ssh-password.dpapi").read_text(encoding="ascii"))
    return win32crypt.CryptUnprotectData(blob, None, None, None, 0)[1].decode("utf-16le")

@contextlib.contextmanager
def connect(index):
    with paramiko.SSHClient() as ssh:
        ssh.load_system_host_keys()
        ssh.connect(NODES[index]["host"], username=NODES[index]["user"], password=secret(),
                    look_for_keys=False, allow_agent=False, timeout=10, auth_timeout=10)
        yield ssh

def run(ssh, command, data=b"", *, admin=False, timeout=120):
    if admin:
        if ssh.get_transport().getpeername()[0] != APP:
            raise ValueError("Container administration is restricted to the application node")
        command = "sudo -kS -p '' -- /bin/sh -ec " + shlex.quote(command)
        data = (secret() + "\n").encode() + data
    prefix = f"set -eu\numask 077\nexport LC_ALL=C\ncd {REMOTE}\n"
    stdin, stdout, stderr = ssh.exec_command(prefix + command, timeout=timeout)
    if data:
        stdin.write(data)
    stdin.channel.shutdown_write()
    result = stdout.read().decode("utf8", "replace")
    errors = stderr.read().decode("utf8", "replace")
    status = stdout.channel.recv_exit_status()
    if status:
        raise RuntimeError(f"remote exit {status}: {errors[-650:]}")
    return result.strip()

def upload(ssh, local, remote):
    with ssh.open_sftp() as sftp:
        sftp.chdir(REMOTE)
        temp = remote + ".part"
        sftp.put(str(local), temp)
        sftp.chmod(temp, 0o600)
        with local.open("rb") as f:
            digest = hashlib.file_digest(f, "sha256").hexdigest()
        actual = run(ssh, "sha256sum " + shlex.quote(temp)).split()[0]
        if actual != digest:
            raise ValueError("Checksum mismatch for " + remote)
        sftp.posix_rename(temp, remote)
    return digest

def write_private(ssh, name, contents):
    with ssh.open_sftp() as sftp:
        sftp.chdir(REMOTE)
        with sftp.open(name + ".part", "wb") as out:
            out.chmod(0o600)
            out.write(contents)
        sftp.posix_rename(name + ".part", name)

def baseline(ssh):
    output = run(ssh, """
df -B1 --output=avail . | tail -1
docker ps --no-trunc --format '{{.ID}} {{.Status}}'
""").splitlines()
    statuses = output[1:]
    gib=int(output[0].strip())//(1024**3)
    if gib < 20:
        raise RuntimeError("Insufficient disk space")
    if any(any(flag in line for flag in ("unhealthy", "Restarting", "starting")) for line in statuses):
        raise RuntimeError("Shared host health changed")
    ids = sorted(line.split()[0] for line in statuses)
    return dict(available=str(gib)+"G", services=len(ids),
                fingerprint=hashlib.sha256(" ".join(ids).encode()).hexdigest())
