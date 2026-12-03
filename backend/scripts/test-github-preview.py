"""Exercise the portal APIs against a new, disposable MySQL instance and synthetic accounts."""

import hashlib
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import os
from pathlib import Path
import secrets
import shutil
import socket
import subprocess
import sys
import tempfile
from threading import Thread
import time
from contextlib import ExitStack, contextmanager
from datetime import datetime, timedelta, timezone
from uuid import uuid4

import httpx

ROOT = Path(__file__).resolve().parents[2]


def free_port():
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        return sock.getsockname()[1]


@contextmanager
def service(command, log, **kwargs):
    with log.open("ab") as output:
        process = subprocess.Popen(command, stdout=output, stderr=output, **kwargs)
        try:
            yield process
        finally:
            if process.poll() is None:
                if os.name == "nt":
                    # Windows venv and MySQL launchers can spawn a separate server child.
                    subprocess.run(["taskkill", "/PID", str(process.pid), "/T", "/F"],
                                   capture_output=True)
                else:
                    process.terminate()
            try:
                process.wait(timeout=10)
            except subprocess.TimeoutExpired:
                process.kill()
                process.wait()


def ready(process, probe):
    deadline = time.monotonic() + 60
    while time.monotonic() < deadline:
        if process.poll() is not None:
            raise RuntimeError(f"Service exited during startup: {process.args[0]}")
        try:
            probe()
            return
        except (httpx.HTTPError, subprocess.CalledProcessError):
            time.sleep(0.25)
    raise RuntimeError(f"Timed out waiting for {process.args[0]}")


@contextmanager
def github_fixture():
    state = {"membership": "active", "writes": 0}

    class Handler(BaseHTTPRequestHandler):
        def log_message(self, *args):
            pass

        def reply(self, status, payload=None):
            self.send_response(status)
            self.end_headers()
            if payload is not None:
                self.wfile.write(json.dumps(payload).encode())

        def do_GET(self):
            if self.path == "/orgs/neuroforge-demo/teams/engineering-readers":
                self.reply(200, {"id": 10})
            elif self.path == "/users/ananya-demo":
                self.reply(200, {"id": 20})
            elif self.path == "/orgs/neuroforge-demo/teams/engineering-readers/memberships/ananya-demo":
                if state["membership"] is None:
                    self.reply(404)
                else:
                    self.reply(200, {"state": state["membership"]})
            else:
                self.reply(404)

        def do_DELETE(self):
            assert self.path == "/orgs/neuroforge-demo/teams/engineering-readers/memberships/ananya-demo"
            assert self.headers["Authorization"] == "Bearer synthetic-test-token"
            state["writes"] += 1
            state["membership"] = None
            # Simulate a write that reached GitHub but returned an error to NeuroForge.
            self.reply(503)

        def do_PUT(self):
            assert self.path == "/orgs/neuroforge-demo/teams/engineering-readers/memberships/ananya-demo"
            assert json.loads(self.rfile.read(int(self.headers["Content-Length"]))) == {"role": "member"}
            state["writes"] += 1
            state["membership"] = "pending"
            self.reply(200, {"state": "pending"})

    with ThreadingHTTPServer(("127.0.0.1", 0), Handler) as server:
        thread = Thread(target=server.serve_forever, daemon=True)
        thread.start()
        try:
            yield server.server_port, state
        finally:
            server.shutdown()
            thread.join()


def wait_for_provisioning(hr, path, state):
    deadline = time.monotonic() + 15
    while time.monotonic() < deadline:
        detail = hr.get(path).raise_for_status().json()
        if detail.get("provisioning", {}).get("state") == state:
            return detail
        time.sleep(0.2)
    raise AssertionError(f"Expected provisioning state {state}, got {detail}")



def run(tmp, stack):
    java = Path(os.environ["JAVA_HOME"]) / "bin" / ("java.exe" if os.name == "nt" else "java")
    jar = ROOT / "backend/target/backend-0.1.0.jar"
    if not jar.is_file():
        raise RuntimeError("Build React and package the Spring Boot JAR first.")
    db_port, web_port, ai_port = free_port(), free_port(), free_port()
    assert len({db_port, web_port, ai_port}) == 3
    url = f"http://127.0.0.1:{web_port}"
    ai_url = f"http://127.0.0.1:{ai_port}"
    data = tmp / "data"
    mysql_server = shutil.which("mysqld")
    if not mysql_server:
        raise RuntimeError("Add the MySQL 8 server bin directory to PATH.")
    db_pass = secrets.token_hex(24)
    init = tmp / "bootstrap.sql"
    init.write_text(f"ALTER USER 'root'@'localhost' IDENTIFIED BY '{db_pass}';\n", encoding="ascii")
    common = [mysql_server, "--no-defaults", f"--datadir={data}"]
    subprocess.run([*common, "--initialize-insecure"], check=True)
    db = stack.enter_context(service([*common, "--bind-address=127.0.0.1", "--loose-mysqlx=0", f"--socket={tmp / 'mysql.sock'}",
        f"--port={db_port}", f"--init-file={init}"], tmp / "mysql.log"))

    def sql(statement):
        return subprocess.run(["mysql", "--no-defaults", "--protocol=TCP", "-h127.0.0.1",
            f"-P{db_port}", "-uroot", "-NB"], input=statement, env=dict(os.environ, MYSQL_PWD=db_pass),
            capture_output=True, text=True, check=True).stdout.strip()

    ready(db, lambda: sql("SELECT 1"))
    stack.callback(sql, "SHUTDOWN")
    init.unlink()
    sql("CREATE DATABASE preview; USE preview;\n" + (ROOT / "database/schema.sql").read_text()
        + "\n" + (ROOT / "database/seed.sql").read_text())
    password = secrets.token_urlsafe(24)
    salt = secrets.token_bytes(16)
    digest = (salt + hashlib.pbkdf2_hmac("sha256", password.encode(), salt, 310000)).hex()
    sql(f"UPDATE preview.app_user SET password_hash='{digest}'")
    ai = stack.enter_context(service([sys.executable, "-m", "uvicorn", "app.main:app", "--host",
        "127.0.0.1", "--port", str(ai_port)], tmp / "planner.log", cwd=ROOT / "ai-service",
        env=dict(os.environ, BACKEND_MODE="http", BACKEND_BASE_URL=url, LLM_PROVIDER="none",
                 NO_PROXY="*")))
    ready(ai, lambda: httpx.get(ai_url + "/health", trust_env=False).raise_for_status())

    @contextmanager
    def portal(*options, github_port=None):
        with ExitStack() as services:
            env = dict(os.environ, DB_URL=f"jdbc:mysql://127.0.0.1:{db_port}/preview",
                       DB_USER="root", DB_PASSWORD=db_pass, PORTAL_PLANNER_URL=ai_url,
                       SPRING_PROFILES_ACTIVE="github-preview")
            command = [str(java), "-jar", str(jar)]
            if github_port is not None:
                env.update(SPRING_PROFILES_ACTIVE="", NEUROFORGE_TEST_GITHUB_PORT=str(github_port))
                command = [str(java), "-cp", str(jar), f"-Dloader.path={jar.parent / 'test-classes'}",
                           "-Dloader.main=com.neuroforge.provisioning.LocalGitHubTestApplication",
                           "org.springframework.boot.loader.launch.PropertiesLauncher"]
            app = services.enter_context(service([*command, f"--server.port={web_port}", *options],
                                                 tmp / "spring.log", env=env))
            ready(app, lambda: httpx.get(url + "/portal/session", trust_env=False).raise_for_status())
            clients = []
            for username in ("hr.operations", "department.approver", "security.approver"):
                client = services.enter_context(httpx.Client(base_url=url + "/portal/", trust_env=False, timeout=45))
                client.headers["X-CSRF-TOKEN"] = client.get("session").json()["csrf"]
                client.post("login", data={"username": username, "password": password}).raise_for_status()
                client.headers["X-CSRF-TOKEN"] = client.get("session").json()["csrf"]
                clients.append(client)
            yield clients

    def draft(hr, code="EF-1005", role="MANAGER"):
        today = datetime.now(timezone(timedelta(hours=5, minutes=30))).date()
        return hr.post("planner/role-change", json={"employee_code": code, "target_role": role,
            "details": {"effective_date": str(today), "assignment_type": "PERMANENT",
                        "manager": "EF-1002", "justification": "Preview regression check"}})

    def submit(hr, plan, key=None):
        return hr.post("planner/submit", json={"plan": plan}, headers={"Idempotency-Key": key or str(uuid4())})

    def decision(client, path):
        return client.post(path + "/decisions", json={"decision": "APPROVE"})

    with portal() as (hr, first, second):
        remove = draft(hr).raise_for_status().json()["plan"]
        ops = remove["external_operations"]
        assert len(ops) == 1 and ops[0]["membership"] == "ABSENT" and ops[0]["account"] == "ananya-demo"
        missing = draft(hr, "EF-1006")
        assert missing.status_code == 409 and "EF-1006" in missing.json()["detail"]
        assert submit(hr, {**remove, "external_operations": []}).status_code == 409
        for field in ("account_id", "team_id"):
            forged = [{**ops[0], field: "different"}]
            assert submit(hr, {**remove, "external_operations": forged}).status_code == 409
        key = str(uuid4())
        receipt = submit(hr, remove, key).raise_for_status().json()
        assert submit(hr, remove, key).raise_for_status().json() == receipt
        path = "requests/" + receipt["request_id"]
        for client in (first, second):
            assert client.get(path).raise_for_status().json()["plan"]["external_operations"] == ops
            decision(client, path).raise_for_status()
        assert hr.post(path + "/apply").status_code == 409
        assert hr.get(path).json()["status"] == "APPROVED"
        assert sql("SELECT role FROM preview.employee WHERE employee_code='EF-1005'") == "ENGINEER"
        pending = "requests/" + submit(hr, remove).raise_for_status().json()["request_id"]
        decision(first, pending).raise_for_status()
        local = draft(hr, "EF-1004", "HR").raise_for_status().json()["plan"]
        assert local["external_operations"] == []
        # Simulate a pre-preview row in this disposable schema.
        legacy = "requests/" + submit(hr, local).raise_for_status().json()["request_id"]
        legacy_id = int(legacy.split("/")[1])
        sql("UPDATE preview.access_request SET reviewed_snapshot=JSON_REMOVE(reviewed_snapshot,"
            f"'$.external_operations') WHERE request_id={legacy_id}")
        decision(first, legacy).raise_for_status()
        decision(second, legacy).raise_for_status()
        hr.post(legacy + "/apply").raise_for_status()
        local = draft(hr, "EF-1004", "FINANCE").raise_for_status().json()["plan"]
        local_path = "requests/" + submit(hr, local).raise_for_status().json()["request_id"]
        decision(first, local_path).raise_for_status()
        decision(second, local_path).raise_for_status()
        hr.post(local_path + "/apply").raise_for_status()
        assert hr.get(local_path).json()["status"] == "APPLIED"
        print("PASS reviewed removal, missing account, tampering, replay, two approvers, Apply guard, legacy and local Apply")

    with portal("--pilot.github.team-id=fixture-team-2") as (hr, first, second):
        assert decision(second, pending).status_code == 409
        assert hr.get(pending).json()["approved_count"] == 1
        assert submit(hr, remove).status_code == 409
        fresh = draft(hr).raise_for_status().json()["plan"]
        assert fresh["external_operations"][0]["team_id"] == "fixture-team-2"
        new = "requests/" + submit(hr, fresh).raise_for_status().json()["request_id"]
        assert hr.get(new).json()["approved_count"] == 0
        sql("DELETE FROM preview.employee_permission WHERE employee_code='EF-1005' AND permission_code='GIT_READ'")
        grant = draft(hr, role="ENGINEER").raise_for_status().json()["plan"]
        assert grant["external_operations"][0]["membership"] == "PRESENT"
        print("PASS stale review after restart, fresh approvals required, grant preview")

    sql("INSERT INTO preview.employee_permission(employee_code,permission_code) VALUES('EF-1005','GIT_READ')")
    live_options = ("--pilot.github.enabled=true", "--provisioning.enabled=true", "--provisioning.poll-ms=250",
                    "--pilot.github.version=2", "--pilot.github.connection-id=loopback",
                    "--pilot.github.organization=neuroforge-demo", "--pilot.github.team-id=10",
                    "--pilot.github.team=engineering-readers", "--pilot.github.accounts.EF-1005.id=20",
                    "--pilot.github.accounts.EF-1005.login=ananya-demo")
    with github_fixture() as (github_port, state):
        with portal(*live_options, github_port=github_port) as (hr, first, second):
            remove = draft(hr).raise_for_status().json()["plan"]
            path = "requests/" + submit(hr, remove).raise_for_status().json()["request_id"]
            assert hr.post(path + "/apply").status_code == 409
            decision(first, path).raise_for_status()
            assert hr.post(path + "/apply").status_code == 409
            decision(second, path).raise_for_status()
            assert second.post(path + "/apply").status_code == 403
            hr.post(path + "/apply").raise_for_status()
            failed = wait_for_provisioning(hr, path, "FAILED")
            assert failed["status"] == "APPROVED" and failed["provisioning"]["verified"] == 0
            assert sql("SELECT role FROM preview.employee WHERE employee_code='EF-1005'") == "ENGINEER"
            competing = "requests/" + submit(hr, remove).raise_for_status().json()["request_id"]
            decision(first, competing).raise_for_status()
            decision(second, competing).raise_for_status()
            assert hr.post(competing + "/apply").status_code == 409

        with portal(*live_options, github_port=github_port) as (hr, first, second):
            assert hr.get(path).json()["provisioning"]["state"] == "FAILED"
            hr.post(path + "/apply").raise_for_status()
            applied = wait_for_provisioning(hr, path, "COMPLETED")
            assert applied["status"] == "APPLIED" and applied["provisioning"]["verified"] == 1
            assert state["writes"] == 1
            assert sql("SELECT role FROM preview.employee WHERE employee_code='EF-1005'") == "MANAGER"
            hr.post(path + "/apply").raise_for_status()
            assert state["writes"] == 1

            grant = draft(hr, role="ENGINEER").raise_for_status().json()["plan"]
            grant_path = "requests/" + submit(hr, grant).raise_for_status().json()["request_id"]
            decision(first, grant_path).raise_for_status()
            decision(second, grant_path).raise_for_status()
            hr.post(grant_path + "/apply").raise_for_status()
            failed = wait_for_provisioning(hr, grant_path, "FAILED")
            assert failed["status"] == "APPROVED" and "pending" in failed["provisioning"]["last_error"]
            state["membership"] = "active"
            hr.post(grant_path + "/apply").raise_for_status()
            assert wait_for_provisioning(hr, grant_path, "COMPLETED")["status"] == "APPLIED"
            assert state["writes"] == 2
            print("PASS worker approval gate, failed writes, reservation, restart, revoke readback, pending grant and retry")


if __name__ == "__main__":
    with tempfile.TemporaryDirectory(prefix="neuroforge-preview-") as temp, ExitStack() as stack:
        try:
            run(Path(temp), stack)
        except Exception:
            for filename in ("planner.log", "spring.log"):
                log = Path(temp) / filename
                if log.exists():
                    print(log.read_text(errors="replace")[-8500:], file=sys.stderr)
            raise
