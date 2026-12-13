"""Open a short-lived SSH forward to the isolated integration DB for local Maven tests."""
import os
import socket
import socketserver
import subprocess
import sys
import threading

from cluster import DATA, ENV, REMOTE, ROOT, connect

with connect(3) as app:
    with app.open_sftp() as sftp:
        sftp.chdir(REMOTE)
        password=sftp.open("secrets/db-password").read().decode().strip()
        sftp.get("secrets/db.crt",str(ENV/"test-db.crt"))

    class Forward(socketserver.BaseRequestHandler):
        def handle(self):
            target=app.get_transport().open_channel("direct-tcpip",(DATA,15432),self.client_address)
            # Channel.fileno() creates a Windows notification socket. A late
            # PostgreSQL frame racing its close can tear down the whole SSH link.
            with target:
                target.settimeout(30)
                self.request.settimeout(30)
                def upload():
                    try:
                        while data := self.request.recv(65536):
                            target.sendall(data)
                    finally:
                        target.shutdown_write()

                writer=threading.Thread(target=upload,daemon=True)
                writer.start()
                try:
                    while data := target.recv(65536):
                        self.request.sendall(data)
                finally:
                    self.request.shutdown(socket.SHUT_RDWR)
                    writer.join()

    with socketserver.ThreadingTCPServer(("127.0.0.1",0),Forward) as server:
        server.daemon_threads=True
        threading.Thread(target=server.serve_forever,daemon=True).start()
        env=dict(os.environ,QY_TEST_PASSWORD=password,
                 QY_TEST_URL=f"jdbc:postgresql://127.0.0.1:{server.server_address[1]}/qianyanim_test006"
                             f"?sslmode=verify-ca&sslrootcert={(ENV/'test-db.crt').as_posix()}")
        cmd=[str(ENV/"apache-maven-3.9.16/bin/mvn.cmd"),"-B","-ntp","-f","backend/pom.xml"]
        result=subprocess.run(cmd+(sys.argv[1:] or ["clean","verify"]),env=env,cwd=ROOT)
        server.shutdown()
        sys.exit(result.returncode)
