#!/usr/bin/env python3
"""Loopback HTTPS comparison and rollback drill. Requires Go, Nginx and OpenSSL."""
import hashlib
import http.client
import json
import math
import os
from pathlib import Path
import secrets
import signal
import socket
import ssl
import statistics
import subprocess as sp
import sys
import tempfile
import time
from contextlib import ExitStack

MODULE = Path(__file__).resolve().parents[1] / "integrations/server/presence"
ENDPOINT = "/tv-api/v1/device/status"
HOST = "127.0.0.1"
RELAY = """
import json,sys,signal
from http.server import ThreadingHTTPServer
import api_relay,device_status
s=ThreadingHTTPServer(('127.0.0.1',int(sys.argv[1])),api_relay.Handler)
def reload_fixture(*args):
    with open(sys.argv[2]) as f:
        s.config=json.load(f)
reload_fixture()
signal.signal(signal.SIGHUP, reload_fixture)
s.status=device_status.Store()
s.serve_forever()
"""


def free_port():
    with socket.socket() as sock:
        sock.bind((HOST, 0))
        return sock.getsockname()[1]


def rss(process):
    return int(sp.check_output(["ps", "-o", "rss=", "-p", str(process.pid)])) / 1024


def stop(process):
    process.terminate()
    try:
        process.wait(timeout=4)
    except sp.TimeoutExpired:
        process.kill()
        process.wait()


def check(condition, message):
    if not condition:
        raise RuntimeError(message)


def main(tmp, stack, handoff):
    def launch(args, cwd=tmp):
        process = sp.Popen(args, cwd=cwd, stdout=sp.DEVNULL)
        stack.callback(stop, process)
        return process

    keys = {k: "Bearer " + secrets.token_urlsafe() for k in ("standard", "universal", "serverops-monitor")}
    monitor = keys["serverops-monitor"]
    hashes = {k: hashlib.sha256(v.encode()).hexdigest() for k, v in keys.items()}
    cfg = tmp / "test.json"
    cfg.touch(mode=0o600)
    cfg.write_text(json.dumps({"device_auth_sha256": hashes.pop("standard"), "device_auth_hashes": hashes}))
    sp.run(["go", "build", "-o", tmp / "presence", "."], cwd=MODULE, check=True)
    sp.run(["openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes", "-days", "1",
            "-subj", "/CN=localhost", "-addext", "subjectAltName=IP:127.0.0.1",
            "-keyout", "key.pem", "-out", "cert.pem"], cwd=tmp, check=True, stderr=sp.PIPE)
    tls = ssl.create_default_context(cafile=str(tmp / "cert.pem"))
    ports = {"go": 18791, "python": 18788 if handoff else free_port()}
    check(ports["python"] != ports["go"], "port collision")
    for reserved in [*ports.values(), 18792]:
        with socket.socket() as sock:
            sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
            sock.bind((HOST, reserved))
    servers = {
        "go": launch([tmp / "presence", "-handoff"] if handoff else [tmp / "presence", "-config", cfg]),
        "python": launch([sys.executable, "-B", "-c", RELAY, str(ports["python"]), cfg], MODULE.parent),
    }
    for name, process in servers.items():
        for _ in range(100):
            check(process.poll() is None, f"{name} exited")
            try:
                with socket.create_connection((HOST, ports[name]), timeout=1):
                    break
            except ConnectionRefusedError:
                time.sleep(.05)
        else:
            raise RuntimeError(f"{name} never became ready")
    port = free_port()
    check(port not in ports.values(), "port collision")
    (tmp / "logs").mkdir()
    nginx = ["nginx", "-e", "stderr", "-p", str(tmp) + "/", "-c", "nginx.conf"]
    proxy = None
    worker = None

    def connect():
        return http.client.HTTPSConnection(HOST, port, context=tls, timeout=3)

    def request(c, key, data=None, status=200, path=ENDPOINT):
        c.request("GET" if data is None else "POST", path, data,
                  {"Authorization": key, "Content-Type": "application/json"} if key else {})
        response = c.getresponse()
        body = response.read()
        check(response.status == status, f"unexpected HTTP {response.status}, expected {status}")
        check(response.getheader("Cache-Control") == "no-store", "cache policy")
        return json.loads(body)

    previous = {}

    def switch(name, rollback=False):
        nonlocal proxy, worker
        rule = f"""
  location = {ENDPOINT} {{
   client_max_body_size 4k;
   limit_except GET POST {{ deny all; }}
   proxy_set_header Authorization $http_authorization;
   proxy_set_header Connection close;
   proxy_pass http://127.0.0.1:{ports[name]};
  }}
"""
        (tmp / "nginx.conf").write_text(f"""
daemon off;
pid logs/nginx.pid;
error_log stderr warn;
worker_processes 1;
events {{ worker_connections 128; }}
http {{
 access_log off;
 client_body_temp_path body;
 proxy_temp_path proxy;
 fastcgi_temp_path fastcgi;
 uwsgi_temp_path uwsgi;
 scgi_temp_path scgi;
 server {{
  listen 127.0.0.1:{port} ssl;
  add_header X-Test-Worker $pid always;
  ssl_certificate cert.pem;
  ssl_certificate_key key.pem;
  proxy_http_version 1.0;
  {rule}

 }}
}}
""")
        sp.run(nginx + ["-t"], cwd=tmp, check=True, stderr=sp.PIPE)
        if proxy is None:
            proxy = launch(nginx)
        else:
            proxy.send_signal(signal.SIGHUP)
        for _ in range(100):
            check(all(p.poll() is None for p in [proxy, *servers.values()]), "server exited")
            c = connect()
            try:
                c.request("GET", ENDPOINT, headers={"Authorization": monitor})
                r = c.getresponse()
                body = r.read()
                if r.status == 200:
                    devices = json.loads(body)["devices"]
                    current = int(r.getheader("X-Test-Worker"))
                    if current == worker:
                        time.sleep(.05)
                        continue
                    if handoff:
                        via_go = r.getheader("X-Presence-Mode") == "handoff"
                        if via_go == (name == "go"):
                            check(devices == previous, "state changed across handoff")
                        else:
                            raise RuntimeError("wrong handler")
                    elif rollback:
                        check(devices.get("tv-sdx43", {}).get("seq") == 42, "missing Python marker")
                    else:
                        check(not devices, "expected fresh backend")
                    if worker is not None:
                        # A successful new request does not mean old workers have drained.
                        for _ in range(100):
                            try:
                                os.kill(worker, 0)
                            except ProcessLookupError:
                                break
                            time.sleep(.05)
                        else:
                            raise RuntimeError("previous Nginx worker still active")
                    worker = current
                    return
            except ConnectionRefusedError:
                pass
            finally:
                c.close()
            time.sleep(.05)
        raise RuntimeError("route did not switch to expected backend")

    def exercise(c):
        request(c, None, status=401)
        request(c, keys["standard"], status=403)
        request(c, monitor, status=403, path=ENDPOINT + "?bad=1")
        request(c, keys["standard"], b'{"event":"bad"}', 400)
        c.request("POST", ENDPOINT, b" " * 4097, {"Authorization": keys["standard"]})
        rejected = c.getresponse()
        rejected.read()
        check(rejected.status == 413, "Nginx body limit")
        for profile, device in [("standard", "tv-sdx43"), ("universal", "universal")]:
            for seq, event in enumerate(("on", "beat", "off")):
                data = json.dumps(dict(event=event, seq=seq, health=dict(profile=profile))).encode()
                check(request(c, keys[profile], data) == {"ok": True}, "POST")
                report = request(c, monitor)["devices"][device]
                check(report["event"] == event and report["seq"] == seq and
                      report["health"]["profile"] == profile and report["received"] > 0, "snapshot")

    def measure(c, name):
        samples = []
        payload = b'{"event":"beat","seq":17,"health":{"version":"1.59.0","code":106,"api":{"weather":{"ok":true}}}}'
        for i in range(550):
            start = time.perf_counter_ns()
            if i % 5:
                result = request(c, keys["standard" if i % 2 else "universal"], payload)
                check(result.get("ok") is True, "write")
            else:
                check(len(request(c, monitor)["devices"]) == 2, "read")
            if i >= 50:
                samples.append((time.perf_counter_ns() - start) / 1e6)
        return [round(statistics.median(samples), 3),
                round(sorted(samples)[math.ceil(.95 * len(samples)) - 1], 3),
                round(rss(servers[name]), 2)]

    def rotate_fixture(c):
        # Only the in-process test relay has this signal hook.
        old = keys["standard"]
        keys["standard"] = "Bearer " + secrets.token_urlsafe()
        config = json.loads(cfg.read_text())
        config["device_auth_sha256"] = hashlib.sha256(keys["standard"].encode()).hexdigest()
        cfg.write_text(json.dumps(config))
        servers["python"].send_signal(signal.SIGHUP)
        for _ in range(100):
            c.request("GET", ENDPOINT, headers={"Authorization": old})
            r = c.getresponse()
            r.read()
            if r.status == 401:
                break
            time.sleep(.02)
        else:
            raise RuntimeError("revoked credential still accepted")
        data = b'{"event":"beat","seq":81}'
        request(c, old, data, 401)
        request(c, keys["standard"], data)
        check(request(c, monitor)["devices"]["tv-sdx43"]["seq"] == 81, "credential rotation")

    results = {}
    for name in ("python", "go"):
        switch(name)
        c = connect()
        try:
            if handoff and name == "go":
                rotate_fixture(c)
            exercise(c)
            results[name] = [measure(c, name) for _ in range(3)]
            if name == "python":
                request(c, keys["standard"], b'{"event":"beat","seq":42}')
            if handoff:
                if name == "go":
                    request(c, keys["standard"], b'{"event":"off","seq":99}')
                    print("Handoff RSS sum MiB (shared pages may count twice):",
                          round(sum(rss(p) for p in servers.values()), 2))
                previous = request(c, monitor)["devices"]
        finally:
            c.close()

    # Verify the selected backend and its snapshot before stopping Go.
    switch("python", rollback=True)
    stop(servers["go"])
    c = connect()
    try:
        exercise(c)
    finally:
        c.close()
    if handoff:
        # Keep the second TV asleep while the relay loses all of its memory.
        def direct(port):
            return http.client.HTTPConnection(HOST, port, timeout=4)

        snapshot = request(direct(18788), monitor)
        check(snapshot["devices"]["universal"]["event"] == "off", "sleeping fixture")
        durable = [tmp / "presence", "-gateway", "-standby", "-state", tmp / "state.json", "-config", cfg]
        sp.run([*durable, "-seed"], input=json.dumps(snapshot).encode(), check=True)

        def start(args, port, cwd=tmp):
            proc = launch(args, cwd)
            for _ in range(100):
                check(proc.poll() is None, "process exited unexpectedly")
                try:
                    with socket.create_connection((HOST, port), timeout=1):
                        return proc
                except ConnectionRefusedError:
                    time.sleep(.05)
            raise RuntimeError("startup timeout")

        gateway = start(durable, 18792)
        c = direct(18792)
        check(request(c, monitor)["devices"] == snapshot["devices"], "seed mismatch")
        request(c, keys["standard"], b'{"event":"on","seq":101}')
        check(request(direct(18788), monitor)["devices"]["tv-sdx43"]["seq"] == 101, "standby missed event")
        stop(servers["python"])
        request(c, keys["standard"], b'{"event":"beat","seq":102}')
        saved = request(c, monitor)["devices"]
        check(saved["tv-sdx43"]["seq"] == 102, "independent write")
        c.close()
        stop(gateway)
        relay = start([sys.executable, "-B", "-c", RELAY, "18788", cfg], 18788, MODULE.parent)
        check(not request(direct(18788), monitor)["devices"], "relay not empty")
        old = keys["standard"]
        keys["standard"] = "Bearer " + secrets.token_urlsafe()
        config = json.loads(cfg.read_text())
        config["device_auth_sha256"] = hashlib.sha256(keys["standard"].encode()).hexdigest()
        cfg.write_text(json.dumps(config))
        relay.send_signal(signal.SIGHUP)
        gateway = start(durable, 18792)
        c = direct(18792)
        request(c, old, status=401)
        check(request(c, monitor)["devices"] == saved, "restore after key rotation")
        request(c, keys["standard"], b'{"event":"beat","seq":103}')
        check(request(c, monitor)["devices"]["universal"] == saved["universal"], "lost sleeping TV")
        check(len(request(direct(18788), monitor)["devices"]) == 1, "expected partial standby")
        c.close()
        print("Durable state, sleeping TV, independent write, restart and rotation OK")
    print(json.dumps(results, indent=2))
    print("HTTPS Python -> Go -> Python OK. Rows: p50 ms, p95 ms, backend RSS MiB")


if __name__ == "__main__":
    for handoff in (False, True):
        print("Mode:", "handoff" if handoff else "standalone", flush=True)
        with tempfile.TemporaryDirectory() as directory, ExitStack() as stack:
            main(Path(directory), stack, handoff)
