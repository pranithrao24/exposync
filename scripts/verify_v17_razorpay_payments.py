"""Phase 13.3A isolated MySQL 9.7.4 verification for Razorpay Test Mode, Webhooks, Subscriptions, FREE workflow & V16 concurrency."""
import base64
import concurrent.futures
from datetime import datetime, timedelta, timezone
import hashlib
import hmac
import http.client
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import os
from pathlib import Path
import secrets
import shutil
import socket
import subprocess
import threading
import time

ROOT = Path(__file__).resolve().parents[1]
MYSQL_BIN = Path(os.environ.get(
    "EXPOSYNC_TEST_MYSQL_BIN",
    r"C:\Users\sajeed\mysql-9.7.4-isolated\mysql-9.7.4-winx64\bin",
))
BACKUP_SQL = Path(os.environ.get(
    "EXPOSYNC_RESTORE_SQL",
    r"C:\Users\sajeed\exposync-backups\exposync-railway-20261212-164902Z.sql",
))
EXPECTED_BACKUP_SHA256 = "0027e4dcf62539e6960d8a7dc84402b6fbb9bcf3df9f3fabd3e682d7b4c5a1eb"
CREDS_FILE = Path(os.environ.get(
    "EXPOSYNC_DEMO_CREDS",
    r"C:\Users\sajeed\exposync-backups\demo-credentials-PRIVATE.json",
))
JAVA_EXE = Path(os.environ.get("JAVA_HOME", r"C:\Program Files\Eclipse Adoptium\jdk-21.0.10.7-hotspot")) / "bin" / "java.exe"
if not JAVA_EXE.exists():
    JAVA_EXE = Path("java")

WORK = ROOT / ".cache" / ("razorpay-v17-test-" + secrets.token_hex(6))
SCHEMA = "railway_v17_payments_verify"


def free_port():
    with socket.socket() as listener:
        listener.bind(("127.0.0.1", 0))
        return listener.getsockname()[1]


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        while chunk := f.read(65536):
            h.update(chunk)
    return h.hexdigest()


def hmac_hex(payload: str | bytes, secret: str) -> str:
    raw = payload.encode("utf-8") if isinstance(payload, str) else payload
    return hmac.new(secret.encode("utf-8"), raw, hashlib.sha256).hexdigest()


def run_sql(mysql_port: int, statement: str, database: str | None = None) -> str:
    cmd = [
        str(MYSQL_BIN / "mysql.exe"),
        "--no-defaults",
        "--protocol=TCP",
        "-h127.0.0.1",
        f"-P{mysql_port}",
        "-uroot",
        "-N",
        "-B",
    ]
    if database:
        cmd.append(database)
    res = subprocess.run(cmd, input=statement, text=True, capture_output=True, timeout=60)
    if res.returncode != 0:
        raise RuntimeError(f"MySQL command failed ({res.returncode}): {res.stderr.strip()}")
    return res.stdout.strip()


def restore_backup(mysql_port: int, schema: str, sql_path: Path):
    run_sql(mysql_port, f"CREATE DATABASE `{schema}` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;")
    cmd = [
        str(MYSQL_BIN / "mysql.exe"),
        "--no-defaults",
        "--protocol=TCP",
        "-h127.0.0.1",
        f"-P{mysql_port}",
        "-uroot",
        schema,
    ]
    with sql_path.open("rb") as f:
        res = subprocess.run(cmd, stdin=f, capture_output=True, timeout=120)
    if res.returncode != 0:
        raise RuntimeError(f"Backup restore failed ({res.returncode}): {res.stderr.decode(errors='replace')}")


def wait_for_health(app_port: int, proc: subprocess.Popen, log_name: str):
    for _ in range(120):
        if proc.poll() is not None:
            err_tail = ""
            if (WORK / log_name).exists():
                err_tail = "\n".join((WORK / log_name).read_text(encoding="utf-8", errors="replace").splitlines()[-25:])
            raise RuntimeError(f"Backend exited early ({proc.returncode})\n{err_tail}")
        try:
            conn = http.client.HTTPConnection("127.0.0.1", app_port, timeout=2)
            conn.request("GET", "/api/v1/health/db")
            resp = conn.getresponse()
            body = resp.read().decode()
            conn.close()
            if resp.status == 200 and '"UP"' in body:
                return
        except OSError:
            pass
        time.sleep(0.5)
    raise RuntimeError("Backend startup timed out")


def http_json(port: int, method: str, path: str, token: str | None = None, payload=None, extra_headers=None):
    headers = {"Accept": "application/json", "X-ExpoSync-Auth": "1"}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    if extra_headers:
        headers.update(extra_headers)
    body = None
    if payload is not None:
        if isinstance(payload, (bytes, bytearray)):
            body = bytes(payload)
        elif isinstance(payload, str):
            body = payload.encode("utf-8")
        else:
            body = json.dumps(payload).encode("utf-8")
        headers.setdefault("Content-Type", "application/json")
    conn = http.client.HTTPConnection("127.0.0.1", port, timeout=20)
    conn.request(method, path, body=body, headers=headers)
    resp = conn.getresponse()
    raw = resp.read()
    conn.close()
    text = raw.decode("utf-8", errors="replace")
    parsed = json.loads(text) if raw and "json" in (resp.getheader("Content-Type") or "").lower() else text
    return resp.status, parsed, text


def login(port: int, email: str, password: str) -> tuple[str, int]:
    st, body, _ = http_json(port, "POST", "/api/v1/auth/login", payload={"email": email, "password": password})
    assert st == 200, f"Login failed with HTTP {st}"
    return body["accessToken"], int(body["account"]["id"])


def stop_proc(proc: subprocess.Popen | None):
    if proc is not None and proc.poll() is None:
        proc.terminate()
        try:
            proc.wait(timeout=15)
        except subprocess.TimeoutExpired:
            proc.kill()


def stop_mysql(mysql_proc: subprocess.Popen | None, mysql_port: int):
    if mysql_proc is None:
        return
    try:
        subprocess.run(
            [str(MYSQL_BIN / "mysqladmin.exe"), "--no-defaults", "--protocol=TCP",
             "-h127.0.0.1", f"-P{mysql_port}", "-uroot", "shutdown"],
            check=False, capture_output=True, timeout=15,
        )
    finally:
        stop_proc(mysql_proc)


def resolve_jar_path() -> Path:
    env_jar = os.environ.get("EXPOSYNC_VERIFICATION_JAR")
    if env_jar and Path(env_jar).exists():
        return Path(env_jar)
    default_jar = ROOT / "backend" / "target" / "exposync-0.1.0.jar"
    if default_jar.exists():
        return default_jar
    raise FileNotFoundError("Set EXPOSYNC_VERIFICATION_JAR to a packaged exposync-0.1.0.jar")


class LoopbackRazorpayStub:
    """Isolated local HTTP test stub simulating Razorpay /v1/orders & /v1/payments endpoints."""

    def __init__(self, port: int, key_id: str, key_secret: str):
        self.expected_auth = "Basic " + base64.b64encode(f"{key_id}:{key_secret}".encode("utf-8")).decode("ascii")
        self.orders = {}
        self.payments = {}
        self.lock = threading.Lock()
        self.seq = 0
        outer = self

        class Handler(BaseHTTPRequestHandler):
            def log_message(self, format, *args):
                return

            def _read_json(self):
                if "chunked" in (self.headers.get("Transfer-Encoding") or "").lower():
                    chunks = bytearray()
                    while True:
                        size = int(self.rfile.readline().split(b";", 1)[0].strip(), 16)
                        if size == 0:
                            while self.rfile.readline() not in (b"\r\n", b"\n", b""):
                                pass
                            break
                        chunks.extend(self.rfile.read(size))
                        self.rfile.read(2)
                    raw_req = bytes(chunks)
                else:
                    length = int(self.headers.get("Content-Length", "0"))
                    raw_req = self.rfile.read(length)
                return json.loads(raw_req.decode("utf-8"))

            def do_POST(self):
                if self.headers.get("Authorization") != outer.expected_auth:
                    self.send_response(401)
                    self.end_headers()
                    return
                body = self._read_json()
                if self.path == "/v1/orders":
                    with outer.lock:
                        outer.seq += 1
                        oid = f"order_test_{outer.seq:04d}"
                        order = {
                            "id": oid,
                            "entity": "order",
                            "amount": body["amount"],
                            "currency": body["currency"],
                            "receipt": body["receipt"],
                            "status": "created",
                        }
                        outer.orders[oid] = order
                    raw = json.dumps(order).encode("utf-8")
                    self.send_response(200)
                    self.send_header("Content-Type", "application/json")
                    self.send_header("Content-Length", str(len(raw)))
                    self.end_headers()
                    self.wfile.write(raw)
                    return
                self.send_response(404)
                self.end_headers()

            def do_GET(self):
                if self.headers.get("Authorization") != outer.expected_auth:
                    self.send_response(401)
                    self.end_headers()
                    return
                if self.path.startswith("/v1/orders/") and self.path.endswith("/payments"):
                    oid = self.path.split("/")[3]
                    with outer.lock:
                        items = [p for p in outer.payments.values() if p["order_id"] == oid]
                    raw = json.dumps({"entity": "collection", "count": len(items), "items": items}).encode("utf-8")
                    self.send_response(200)
                    self.send_header("Content-Type", "application/json")
                    self.send_header("Content-Length", str(len(raw)))
                    self.end_headers()
                    self.wfile.write(raw)
                    return
                if self.path.startswith("/v1/orders/"):
                    oid = self.path.rsplit("/", 1)[-1]
                    with outer.lock:
                        order = outer.orders.get(oid)
                    if order:
                        raw = json.dumps(order).encode("utf-8")
                        self.send_response(200)
                        self.send_header("Content-Type", "application/json")
                        self.send_header("Content-Length", str(len(raw)))
                        self.end_headers()
                        self.wfile.write(raw)
                        return
                if self.path.startswith("/v1/payments/"):
                    pid = self.path.rsplit("/", 1)[-1]
                    with outer.lock:
                        payment = outer.payments.get(pid)
                    if payment:
                        raw = json.dumps(payment).encode("utf-8")
                        self.send_response(200)
                        self.send_header("Content-Type", "application/json")
                        self.send_header("Content-Length", str(len(raw)))
                        self.end_headers()
                        self.wfile.write(raw)
                        return
                self.send_response(404)
                self.end_headers()

        self.server = ThreadingHTTPServer(("127.0.0.1", port), Handler)
        self.thread = threading.Thread(target=self.server.serve_forever, daemon=True)

    def register_captured(self, payment_id: str, order_id: str, amount_minor: int, currency: str = "INR"):
        with self.lock:
            self.payments[payment_id] = {
                "id": payment_id,
                "entity": "payment",
                "order_id": order_id,
                "amount": amount_minor,
                "currency": currency,
                "status": "captured",
                "method": "card",
                "error_description": None,
            }
            if order_id in self.orders:
                self.orders[order_id]["status"] = "paid"

    def start(self):
        self.thread.start()

    def close(self):
        self.server.shutdown()
        self.server.server_close()
        self.thread.join(timeout=3)


def isolated_env(mysql_port: int, app_port: int, active_profiles: str) -> dict[str, str]:
    db_url = f"jdbc:mysql://127.0.0.1:{mysql_port}/{SCHEMA}?useSSL=false&allowPublicKeyRetrieval=true"
    assert db_url.startswith("jdbc:mysql://127.0.0.1:"), "Refusing non-loopback database connection"
    clean_env = {}
    for k, v in os.environ.items():
        if not any(k.startswith(p) for p in (
            "SPRING_", "MYSQL", "DATABASE_", "JWT_", "RAZORPAY_", "EXPOSYNC_", "GOOGLE_", "PORT", "RAILWAY_"
        )):
            clean_env[k] = v
    clean_env.update({
        "SPRING_PROFILES_ACTIVE": active_profiles,
        "PORT": str(app_port),
        "SERVER_ADDRESS": "127.0.0.1",
        "EXPOSYNC_DB_URL": db_url,
        "EXPOSYNC_DB_USERNAME": "root",
        "EXPOSYNC_DB_PASSWORD": "",
        "EXPOSYNC_FLYWAY_USERNAME": "root",
        "EXPOSYNC_FLYWAY_PASSWORD": "",
        "EXPOSYNC_JWT_SECRET": base64.b64encode(secrets.token_bytes(32)).decode("ascii"),
        "EXPOSYNC_EMAIL_MODE": "disabled",
        "EXPOSYNC_COOKIE_SECURE": "false",
        "EXPOSYNC_GOOGLE_ENABLED": "false",
        "EXPOSYNC_PUBLIC_VERIFY_BASE_URL": "http://localhost:5173/verify-certificate",
    })
    return clean_env


def main():
    assert BACKUP_SQL.exists(), "Production backup SQL file is missing"
    assert sha256_file(BACKUP_SQL) == EXPECTED_BACKUP_SHA256, "Backup SHA-256 mismatch"
    assert CREDS_FILE.exists(), "Demo credentials file is missing"
    raw_creds = json.loads(CREDS_FILE.read_text(encoding="utf-8"))
    creds = {item["email"]: item["password"] for item in raw_creds["accounts"]} if "accounts" in raw_creds else raw_creds
    jar_path = resolve_jar_path()

    WORK.mkdir(parents=True, exist_ok=True)
    data_dir = WORK / "mysql-data"
    data_dir.mkdir(parents=True, exist_ok=True)
    mysql_port = free_port()
    unconf_port = free_port()
    live_key_port = free_port()
    app_port = free_port()
    stub_port = free_port()

    key_id = "rzp_test_" + secrets.token_hex(6)
    key_secret = secrets.token_hex(24)
    webhook_secret = secrets.token_hex(24)
    stub = LoopbackRazorpayStub(stub_port, key_id, key_secret)
    stub.start()

    mysql_proc = None
    unconf_proc = None
    live_proc = None
    app_proc = None

    try:
        init_res = subprocess.run(
            [str(MYSQL_BIN / "mysqld.exe"), "--no-defaults", "--initialize-insecure", f"--datadir={data_dir}"],
            capture_output=True, text=True, timeout=120,
        )
        assert init_res.returncode == 0, init_res.stderr
        mysql_proc = subprocess.Popen(
            [str(MYSQL_BIN / "mysqld.exe"), "--no-defaults", f"--datadir={data_dir}",
             "--bind-address=127.0.0.1", f"--port={mysql_port}", "--mysqlx=0"],
            stdout=(WORK / "mysqld.out.log").open("w", encoding="utf-8"),
            stderr=(WORK / "mysqld.err.log").open("w", encoding="utf-8"),
        )
        for _ in range(80):
            try:
                if run_sql(mysql_port, "SELECT VERSION();").startswith("9.7."):
                    break
            except Exception:
                time.sleep(0.25)
        version = run_sql(mysql_port, "SELECT VERSION();")
        assert version.startswith("9.7.4"), version

        restore_backup(mysql_port, SCHEMA, BACKUP_SQL)
        assert int(run_sql(mysql_port, f"SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='{SCHEMA}';")) == 58

        # A. Live key safety check: rzp_live_ MUST fail fast at startup before serving traffic
        live_env = isolated_env(mysql_port, live_key_port, "mysql")
        live_env.update({
            "EXPOSYNC_RAZORPAY_KEY_ID": "rzp_live_forbidden_check",
            "EXPOSYNC_RAZORPAY_KEY_SECRET": "dummy_secret",
        })
        live_proc = subprocess.Popen(
            [str(JAVA_EXE), "-jar", str(jar_path), f"--server.port={live_key_port}", "--server.address=127.0.0.1"],
            env=live_env, cwd=str(WORK),
            stdout=(WORK / "live_key.err.log").open("w", encoding="utf-8"),
            stderr=subprocess.STDOUT,
        )
        rc = live_proc.wait(timeout=30)
        assert rc != 0, "Expected rzp_live_ key startup to fail closed"

        # B. Unconfigured startup check (mysql profile, EXPOSYNC_RAZORPAY_* unset -> UP, payments return 503)
        unconf_env = isolated_env(mysql_port, unconf_port, "mysql")
        unconf_proc = subprocess.Popen(
            [str(JAVA_EXE), "-jar", str(jar_path), f"--server.port={unconf_port}", "--server.address=127.0.0.1"],
            env=unconf_env, cwd=str(WORK),
            stdout=(WORK / "unconf.log").open("w", encoding="utf-8"),
            stderr=subprocess.STDOUT,
        )
        wait_for_health(unconf_port, unconf_proc, "unconf.log")
        st_wh, _, _ = http_json(unconf_port, "POST", "/api/v1/payments/webhooks/razorpay",
                                payload={"event": "payment.captured"}, extra_headers={"X-Razorpay-Signature": "abc"})
        assert st_wh == 503, f"Expected 503 on unconfigured webhook, got {st_wh}"
        col_tmp_tok, _ = login(unconf_port, "college.admin@exposync.example", creds["college.admin@exposync.example"])
        st_sub, sub_plan_resp, _ = http_json(unconf_port, "GET", "/api/v1/college/subscription/plans", col_tmp_tok)
        assert st_sub == 200 and len(sub_plan_resp) >= 1
        stop_proc(unconf_proc)
        unconf_proc = None

        # Verify Flyway V16 + V17 cleanly applied & baseline intact
        v17_row = run_sql(
            mysql_port,
            "SELECT MAX(CAST(version AS UNSIGNED)), SUM(success=1), SUM(success=0), "
            "(SELECT COUNT(*) FROM users), (SELECT COUNT(*) FROM organizations), "
            "(SELECT COUNT(*) FROM subscription_plans), (SELECT COUNT(*) FROM organization_verification_documents), "
            "(SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE()) "
            "FROM flyway_schema_history;",
            database=SCHEMA,
        ).split("\t")
        assert v17_row == ["17", "17", "0", "7", "2", "4", "5", "67"], v17_row

        # C. Boot full Test Mode fixture (isolated dev,mysql with loopback Razorpay stub)
        app_env = isolated_env(mysql_port, app_port, "dev,mysql")
        app_env.update({
            "EXPOSYNC_RAZORPAY_KEY_ID": key_id,
            "EXPOSYNC_RAZORPAY_KEY_SECRET": key_secret,
            "EXPOSYNC_RAZORPAY_WEBHOOK_SECRET": webhook_secret,
            "EXPOSYNC_RAZORPAY_API_BASE_URL": f"http://127.0.0.1:{stub_port}/v1",
        })
        app_proc = subprocess.Popen(
            [str(JAVA_EXE), "-jar", str(jar_path), f"--server.port={app_port}", "--server.address=127.0.0.1"],
            env=app_env, cwd=str(WORK),
            stdout=(WORK / "app.log").open("w", encoding="utf-8"),
            stderr=subprocess.STDOUT,
        )
        wait_for_health(app_port, app_proc, "app.log")

        col_admin_tok, _ = login(app_port, "college.admin@exposync.example", creds["college.admin@exposync.example"])
        faculty_tok, _ = login(app_port, "faculty@exposync.example", creds["faculty@exposync.example"])
        ind_admin_tok, _ = login(app_port, "industry.admin@exposync.example", creds["industry.admin@exposync.example"])
        mentor_tok, _ = login(app_port, "mentor@exposync.example", creds["mentor@exposync.example"])
        student_tok, student_id = login(app_port, "student@exposync.example", creds["student@exposync.example"])

        start_utc = (datetime.now(timezone.utc) + timedelta(days=5)).strftime("%Y-%m-%dT%H:%M:%SZ")
        end_utc = (datetime.now(timezone.utc) + timedelta(days=5, hours=4)).strftime("%Y-%m-%dT%H:%M:%SZ")

        # -----------------------------------------------------------------
        # PART 1: 20-Step Booking Payment Workflow (PAID opportunity)
        # -----------------------------------------------------------------
        st, paid_opp, _ = http_json(app_port, "POST", "/api/v1/industry/opportunities", ind_admin_tok, {
            "title": "Paid Robotics Automation Workshop",
            "exposureType": "PRACTICAL_TRAINING",
            "description": "Hands-on robotic assembly cell programming and safety calibration.",
            "deliveryMode": "ON_SITE",
            "location": "Hyderabad Plant 1",
            "pricingType": "PAID",
            "basePrice": 500.00,
            "currency": "INR",
            "eligibilityCriteria": "3rd year engineering students",
            "safetyNotes": "Safety glasses and closed-toe shoes mandatory",
        })
        assert st == 201 and paid_opp["status"] == "DRAFT"
        paid_opp_id = paid_opp["id"]
        st, _, _ = http_json(app_port, "PATCH", f"/api/v1/industry/opportunities/{paid_opp_id}/status",
                             ind_admin_tok, {"status": "PUBLISHED"})
        assert st == 200

        st, paid_sess, _ = http_json(app_port, "POST", f"/api/v1/industry/opportunities/{paid_opp_id}/sessions",
                                     ind_admin_tok, {
                                         "title": "Morning Paid Cohort",
                                         "startAt": start_utc,
                                         "endAt": end_utc,
                                         "capacity": 5,
                                         "pricingType": "PAID",
                                         "price": 500.00,
                                         "currency": "INR",
                                         "state": "OPEN",
                                     })
        assert st == 201
        paid_sess_id = paid_sess["id"]

        st, part_req, _ = http_json(app_port, "POST", "/api/v1/student/participation-requests", student_tok, {
            "opportunityId": paid_opp_id,
            "sessionId": paid_sess_id,
            "reason": "Want hands-on robotic assembly training.",
            "learningObjectives": "Program safe collaborative robotics trajectories.",
            "eligibilityConfirmed": True,
            "safetyAcknowledged": True,
        })
        assert st == 201
        pr_id = part_req["id"]

        st, _, _ = http_json(app_port, "POST", f"/api/v1/college/participation-requests/{pr_id}/decision",
                             faculty_tok, {"action": "NOMINATE", "remarks": "Verified CSE student"})
        assert st == 200
        st, _, _ = http_json(app_port, "POST", f"/api/v1/industry/participation-requests/{pr_id}/decision",
                             ind_admin_tok, {"action": "APPROVE", "remarks": "Accepted into cohort"})
        assert st == 200

        st, paid_bk, _ = http_json(app_port, "POST", "/api/v1/college/bookings", col_admin_tok, {
            "opportunityId": paid_opp_id,
            "sessionId": paid_sess_id,
            "departmentId": 1,
            "participantCount": 1,
            "selectedStudentIds": [student_id],
            "approvedParticipationRequestId": pr_id,
            "submitImmediately": True,
        })
        assert st == 201 and paid_bk["bookingStatus"] == "REQUESTED" and paid_bk["paymentStatus"] == "PENDING"
        paid_bk_id = paid_bk["id"]

        st, app_bk, _ = http_json(app_port, "POST", f"/api/v1/industry/bookings/{paid_bk_id}/decision",
                                  ind_admin_tok, {"action": "APPROVE", "remarks": "Approved awaiting payment"})
        assert st == 200 and app_bk["bookingStatus"] == "APPROVED" and app_bk["paymentStatus"] == "PENDING", (st, app_bk)

        st, _, _ = http_json(app_port, "POST", f"/api/v1/industry/bookings/{paid_bk_id}/confirm", ind_admin_tok)
        assert st == 409

        # Faculty cannot initiate payment; Student cannot see providerOrderId
        st, _, _ = http_json(app_port, "POST", f"/api/v1/college/bookings/{paid_bk_id}/payments/initiate",
                             faculty_tok, {"acknowledgementNote": "Unauthorized faculty try"})
        assert st == 403

        st, pay1, pay1_raw = http_json(app_port, "POST", f"/api/v1/college/bookings/{paid_bk_id}/payments/initiate",
                                      col_admin_tok, {"acknowledgementNote": "Finance approved"})
        assert st == 201 and pay1["paymentStatus"] == "INITIATED" and pay1["amountMinor"] == 50000
        assert pay1["providerKeyId"] == key_id
        assert key_secret not in pay1_raw and webhook_secret not in pay1_raw
        pay1_id = pay1["id"]
        order1_id = pay1["providerOrderId"]

        # Duplicate initiate rejected; student payments redacted
        st, _, _ = http_json(app_port, "POST", f"/api/v1/college/bookings/{paid_bk_id}/payments/initiate",
                             col_admin_tok, {"acknowledgementNote": "Dup"})
        assert st == 409
        st, stu_pays, _ = http_json(app_port, "GET", "/api/v1/student/payments", student_tok)
        assert st == 200 and stu_pays["items"][0]["providerOrderId"] is None

        # Invalid signature rejected (400) -> fail -> safe retry -> valid verify -> duplicate verify idempotent
        st, _, _ = http_json(app_port, "POST", f"/api/v1/college/payments/{pay1_id}/verify", col_admin_tok, {
            "providerOrderId": order1_id, "providerPaymentId": "pay_bad_001", "providerSignature": "bad_sig"
        })
        assert st == 400

        st, fail1, _ = http_json(app_port, "POST", f"/api/v1/college/payments/{pay1_id}/fail", col_admin_tok, {
            "failureReason": "Card declined in test modal"
        })
        assert st == 200 and fail1["paymentStatus"] == "FAILED" and fail1["bookingStatus"] == "APPROVED"

        st, pay2, _ = http_json(app_port, "POST", f"/api/v1/college/payments/{pay1_id}/retry", col_admin_tok, {
            "acknowledgementNote": "Retry with UPI test"
        })
        assert st == 201 and pay2["attemptNumber"] == 2 and pay2["providerOrderId"] != order1_id
        pay2_id = pay2["id"]
        order2_id = pay2["providerOrderId"]

        pid_ok = "pay_test_ok_001"
        stub.register_captured(pid_ok, order2_id, 50000, "INR")
        sig_ok = hmac_hex(f"{order2_id}|{pid_ok}", key_secret)
        st, verified, _ = http_json(app_port, "POST", f"/api/v1/college/payments/{pay2_id}/verify", col_admin_tok, {
            "providerOrderId": order2_id, "providerPaymentId": pid_ok, "providerSignature": sig_ok
        })
        assert st == 200 and verified["paymentStatus"] == "SUCCEEDED" and verified["bookingStatus"] == "CONFIRMED"

        st, replay, _ = http_json(app_port, "POST", f"/api/v1/college/payments/{pay2_id}/verify", col_admin_tok, {
            "providerOrderId": order2_id, "providerPaymentId": pid_ok, "providerSignature": sig_ok
        })
        assert st == 200 and replay["paymentStatus"] == "SUCCEEDED"

        # -----------------------------------------------------------------
        # PART 2: Webhook Verification (Booking + Subscription + Safety)
        # -----------------------------------------------------------------
        st, paid_bk_wh, _ = http_json(app_port, "POST", "/api/v1/college/bookings", col_admin_tok, {
            "opportunityId": paid_opp_id, "sessionId": paid_sess_id, "departmentId": 1,
            "participantCount": 1, "selectedStudentIds": [], "submitImmediately": True,
        })
        assert st == 201
        bk_wh_id = paid_bk_wh["id"]
        st, _, _ = http_json(app_port, "POST", f"/api/v1/industry/bookings/{bk_wh_id}/decision",
                             ind_admin_tok, {"action": "APPROVE", "remarks": "Approve for webhook test"})
        assert st == 200
        st, wh_tx, _ = http_json(app_port, "POST", f"/api/v1/college/bookings/{bk_wh_id}/payments/initiate", col_admin_tok, {})
        assert st == 201
        wh_order = wh_tx["providerOrderId"]

        # Bad/missing signature -> 401
        st, _, _ = http_json(app_port, "POST", "/api/v1/payments/webhooks/razorpay",
                             payload=json.dumps({"event": "payment.captured"}),
                             extra_headers={"X-Razorpay-Signature": "wrong", "X-Razorpay-Event-Id": "evt_bad"})
        assert st == 401
        st, _, _ = http_json(app_port, "POST", "/api/v1/payments/webhooks/razorpay",
                             payload=json.dumps({"event": "payment.captured"}))
        assert st == 401

        # Mismatched amount webhook -> UNMATCHED (does NOT confirm booking)
        bad_amt_body = json.dumps({
            "event": "payment.captured",
            "payload": {"payment": {"entity": {"id": "pay_wh_badamt", "order_id": wh_order, "amount": 100, "currency": "INR", "status": "captured"}}}
        })
        st, res_badamt, _ = http_json(app_port, "POST", "/api/v1/payments/webhooks/razorpay",
                                      payload=bad_amt_body,
                                      extra_headers={"X-Razorpay-Signature": hmac_hex(bad_amt_body, webhook_secret),
                                                     "X-Razorpay-Event-Id": "evt_badamt_1"})
        assert st == 200 and res_badamt["processingStatus"] == "UNMATCHED"

        # Unknown event -> UNMATCHED
        unk_body = json.dumps({
            "event": "refund.created",
            "payload": {"payment": {"entity": {"id": "pay_wh_unk", "order_id": wh_order}}}
        })
        st, res_unk, _ = http_json(app_port, "POST", "/api/v1/payments/webhooks/razorpay",
                                   payload=unk_body,
                                   extra_headers={"X-Razorpay-Signature": hmac_hex(unk_body, webhook_secret),
                                                  "X-Razorpay-Event-Id": "evt_unk_1"})
        assert st == 200 and res_unk["processingStatus"] == "UNMATCHED"

        # Valid booking capture webhook + duplicate delivery check
        cap_body = json.dumps({
            "event": "payment.captured",
            "payload": {"payment": {"entity": {
                "id": "pay_wh_cap_1", "order_id": wh_order, "amount": 50000, "currency": "INR", "status": "captured"
            }}}
        })
        cap_sig = hmac_hex(cap_body, webhook_secret)
        st, res_cap, _ = http_json(app_port, "POST", "/api/v1/payments/webhooks/razorpay",
                                   payload=cap_body,
                                   extra_headers={"X-Razorpay-Signature": cap_sig, "X-Razorpay-Event-Id": "evt_bk_cap_1"})
        assert st == 200 and res_cap["processingStatus"] == "PROCESSED" and res_cap["bookingStatus"] == "CONFIRMED"

        st, res_dup, _ = http_json(app_port, "POST", "/api/v1/payments/webhooks/razorpay",
                                   payload=cap_body,
                                   extra_headers={"X-Razorpay-Signature": cap_sig, "X-Razorpay-Event-Id": "evt_bk_cap_1"})
        assert st == 200 and res_dup["processingStatus"] == "DUPLICATE_IGNORED"

        # -----------------------------------------------------------------
        # PART 3: Subscription Checkout Verification (College & Industry)
        # -----------------------------------------------------------------
        st, _, _ = http_json(app_port, "GET", "/api/v1/college/subscription/plans", student_tok)
        assert st == 403
        st, col_plans, _ = http_json(app_port, "GET", "/api/v1/college/subscription/plans", col_admin_tok)
        assert st == 200
        col_pro = next(p for p in col_plans if not p["freeTier"])
        st, _, _ = http_json(app_port, "POST", "/api/v1/college/subscription/change", faculty_tok,
                             {"action": "ACTIVATE", "planId": col_pro["id"]})
        assert st == 403

        st, col_sub, _ = http_json(app_port, "POST", "/api/v1/college/subscription/change", col_admin_tok,
                                   {"action": "ACTIVATE", "planId": col_pro["id"]})
        assert st == 201 and col_sub["status"] == "PENDING_PAYMENT"
        col_sub_id = col_sub["id"]

        st, sub_tx1, _ = http_json(app_port, "POST", f"/api/v1/college/subscription/{col_sub_id}/payments/initiate", col_admin_tok)
        assert st == 201 and sub_tx1["paymentStatus"] == "INITIATED"
        st, _, _ = http_json(app_port, "POST", f"/api/v1/college/subscription/payments/{sub_tx1['id']}/fail",
                             col_admin_tok, {"failureReason": "Simulated failure"})
        assert st == 200
        st, sub_tx2, _ = http_json(app_port, "POST", f"/api/v1/college/subscription/payments/{sub_tx1['id']}/retry", col_admin_tok)
        assert st == 201 and sub_tx2["attemptNumber"] == 2

        sub_pid = "pay_sub_ok_001"
        stub.register_captured(sub_pid, sub_tx2["providerOrderId"], sub_tx2["amountMinor"], sub_tx2["currency"])
        sub_sig = hmac_hex(f"{sub_tx2['providerOrderId']}|{sub_pid}", key_secret)
        st, sub_done, _ = http_json(app_port, "POST", f"/api/v1/college/subscription/payments/{sub_tx2['id']}/verify",
                                    col_admin_tok, {"providerOrderId": sub_tx2["providerOrderId"],
                                                    "providerPaymentId": sub_pid, "providerSignature": sub_sig})
        assert st == 200 and sub_done["paymentStatus"] == "SUCCEEDED"

        st, col_ov, _ = http_json(app_port, "GET", "/api/v1/college/subscription", col_admin_tok)
        assert st == 200 and col_ov["current"]["status"] == "ACTIVE"
        st, _, _ = http_json(app_port, "POST", "/api/v1/college/subscription/change", col_admin_tok,
                             {"action": "ACTIVATE", "planId": col_pro["id"]})
        assert st == 409

        # Industry subscription settled via signed Razorpay webhook
        st, ind_plans, _ = http_json(app_port, "GET", "/api/v1/industry/subscription/plans", ind_admin_tok)
        ind_pro = next(p for p in ind_plans if not p["freeTier"])
        st, ind_sub, _ = http_json(app_port, "POST", "/api/v1/industry/subscription/change", ind_admin_tok,
                                   {"action": "ACTIVATE", "planId": ind_pro["id"]})
        assert st == 201
        st, ind_tx, _ = http_json(app_port, "POST", f"/api/v1/industry/subscription/{ind_sub['id']}/payments/initiate", ind_admin_tok)
        assert st == 201
        ind_wh_body = json.dumps({
            "event": "payment.captured",
            "payload": {"payment": {"entity": {
                "id": "pay_sub_wh_1", "order_id": ind_tx["providerOrderId"],
                "amount": ind_tx["amountMinor"], "currency": ind_tx["currency"],
                "status": "captured", "notes": {"referenceType": "SUBSCRIPTION"}
            }}}
        })
        st, ind_wh_res, _ = http_json(app_port, "POST", "/api/v1/payments/webhooks/razorpay", payload=ind_wh_body,
                                      extra_headers={"X-Razorpay-Signature": hmac_hex(ind_wh_body, webhook_secret),
                                                     "X-Razorpay-Event-Id": "evt_sub_cap_1"})
        assert st == 200 and ind_wh_res["processingStatus"] == "PROCESSED"
        st, ind_ov, _ = http_json(app_port, "GET", "/api/v1/industry/subscription", ind_admin_tok)
        assert st == 200 and ind_ov["current"]["status"] == "ACTIVE"

        # -----------------------------------------------------------------
        # PART 4: FREE Workflow Regression (Booking -> Certificate)
        # -----------------------------------------------------------------
        st, free_opp, _ = http_json(app_port, "POST", "/api/v1/industry/opportunities", ind_admin_tok, {
            "title": "Free CNC Industrial Visit",
            "exposureType": "INDUSTRIAL_VISIT",
            "description": "Guided tour of CNC production lines and quality inspection floor.",
            "deliveryMode": "ON_SITE",
            "location": "Hyderabad Plant 2",
            "pricingType": "FREE",
            "basePrice": 0.00,
            "currency": "INR",
        })
        assert st == 201
        free_opp_id = free_opp["id"]
        st, _, _ = http_json(app_port, "PATCH", f"/api/v1/industry/opportunities/{free_opp_id}/status",
                             ind_admin_tok, {"status": "PUBLISHED"})
        assert st == 200
        free_start_utc = (datetime.now(timezone.utc) + timedelta(seconds=10)).strftime("%Y-%m-%dT%H:%M:%SZ")
        free_end_utc = (datetime.now(timezone.utc) + timedelta(hours=2)).strftime("%Y-%m-%dT%H:%M:%SZ")
        st, free_sess, _ = http_json(app_port, "POST", f"/api/v1/industry/opportunities/{free_opp_id}/sessions",
                                     ind_admin_tok, {
                                         "title": "Free Morning Batch", "startAt": free_start_utc, "endAt": free_end_utc,
                                         "capacity": 10, "pricingType": "FREE", "price": 0.00, "currency": "INR", "state": "OPEN"
                                     })
        assert st == 201
        free_sess_id = free_sess["id"]

        st, free_bk, _ = http_json(app_port, "POST", "/api/v1/college/bookings", faculty_tok, {
            "opportunityId": free_opp_id, "sessionId": free_sess_id, "departmentId": 1,
            "participantCount": 1, "selectedStudentIds": [student_id], "submitImmediately": True
        })
        assert st == 201 and free_bk["paymentStatus"] == "NOT_REQUIRED"
        free_bk_id = free_bk["id"]

        # Confirm without payment!
        st, free_conf, _ = http_json(app_port, "POST", f"/api/v1/industry/bookings/{free_bk_id}/confirm", ind_admin_tok)
        assert st == 200 and free_conf["bookingStatus"] == "CONFIRMED" and free_conf["paymentStatus"] == "NOT_REQUIRED"
        st, _, _ = http_json(app_port, "POST", f"/api/v1/college/bookings/{free_bk_id}/payments/initiate", col_admin_tok, {})
        assert st == 409

        # Attendance + Assessment + Certificate eligibility remains functional
        st, _, _ = http_json(app_port, "POST", f"/api/v1/industry/sessions/{free_sess_id}/attendance/window/open", ind_admin_tok, {})
        assert st == 200
        bp_id = int(run_sql(mysql_port, f"SELECT id FROM booking_participants WHERE booking_id={free_bk_id} AND student_user_id={student_id};", SCHEMA))
        st, _, _ = http_json(app_port, "POST", f"/api/v1/industry/attendance/{bp_id}/manual", ind_admin_tok,
                             {"targetStatus": "VERIFIED", "reason": "Verified arrival at Plant 2 gate"})
        assert st == 200
        st, _, _ = http_json(app_port, "POST", f"/api/v1/industry/sessions/{free_sess_id}/attendance/window/close", ind_admin_tok, {})
        assert st == 200
        past_start = (datetime.now(timezone.utc) - timedelta(hours=2)).strftime("%Y-%m-%dT%H:%M:%SZ")
        past_end = (datetime.now(timezone.utc) - timedelta(seconds=5)).strftime("%Y-%m-%dT%H:%M:%SZ")
        st, _, _ = http_json(app_port, "PUT", f"/api/v1/industry/opportunities/{free_opp_id}/sessions/{free_sess_id}",
                             ind_admin_tok, {
                                 "title": "Free Morning Batch", "startAt": past_start, "endAt": past_end,
                                 "capacity": 10, "pricingType": "FREE", "price": 0.00, "currency": "INR", "state": "OPEN"
                             })
        assert st == 200
        st, _, _ = http_json(app_port, "POST", f"/api/v1/industry/sessions/{free_sess_id}/attendance/finalize", ind_admin_tok)
        assert st == 200

        mentor_id = int(run_sql(mysql_port, "SELECT id FROM users WHERE email_normalized='mentor@exposync.example';", SCHEMA))
        st, _, _ = http_json(app_port, "POST", f"/api/v1/industry/sessions/{free_sess_id}/mentors",
                             ind_admin_tok, {"mentorUserId": mentor_id})
        assert st in (200, 201)

        st, assess, assess_raw = http_json(app_port, "POST", "/api/v1/industry/assessments", mentor_tok, {
            "bookingParticipantId": bp_id,
            "criterionScores": [
                {"criterionCode": c, "score": 5, "comment": f"{c} strong"}
                for c in (
                    "TECHNICAL_UNDERSTANDING", "PRACTICAL_PERFORMANCE", "PROFESSIONAL_BEHAVIOUR",
                    "COMMUNICATION", "SAFETY_AWARENESS", "PARTICIPATION_ENGAGEMENT"
                )
            ],
            "skillRatings": [
                {
                    "skillCode": "CNC_SAFETY",
                    "skillName": "CNC Safety Compliance",
                    "category": "TECHNICAL",
                    "rating": 5,
                    "comment": "Verified practical competency",
                }
            ],
            "mentorFeedback": "Demonstrated excellent industrial safety compliance.",
        })
        assert st == 201, (st, assess, assess_raw)
        assess_id = assess["id"]
        st, sub_a, sub_a_raw = http_json(app_port, "POST", f"/api/v1/industry/assessments/{assess_id}/submit", mentor_tok)
        assert st == 200, (st, sub_a, sub_a_raw)
        st, rev_a, rev_a_raw = http_json(app_port, "POST", f"/api/v1/college/assessments/{assess_id}/review",
                             faculty_tok, {"decision": "APPROVED", "rationale": "Verified college record"})
        assert st == 200, (st, rev_a, rev_a_raw)
        st, pub_a, pub_a_raw = http_json(app_port, "POST", f"/api/v1/industry/assessments/{assess_id}/publish",
                             ind_admin_tok, {"reason": "Verified assessment results"})
        assert st == 200, (st, pub_a, pub_a_raw)
        st, cert, cert_raw = http_json(app_port, "POST", "/api/v1/industry/certificates", ind_admin_tok, {
            "bookingParticipantId": bp_id,
            "title": "Free CNC Industrial Visit Certificate",
            "notes": "Issued on completion of FREE industrial visit"
        })
        assert st == 201 and cert["status"] == "ISSUED", (st, cert, cert_raw)

        # -----------------------------------------------------------------
        # PART 5: V16 Concurrent Project Enrollment Capacity Check
        # -----------------------------------------------------------------
        st, proj_race, _ = http_json(app_port, "POST", "/api/v1/industry/projects", ind_admin_tok, {
            "title": "Concurrency Capacity Project",
            "description": "Verify capacity lock under concurrent assignment.",
            "exposureType": "LIVE_INDUSTRY_PROJECT",
            "mode": "INDIVIDUAL",
            "objectives": "Ensure enrolledCount never exceeds capacity.",
            "capacity": 1,
            "startDate": "2026-12-20",
            "deadline": "2027-02-20",
            "publish": True,
        })
        assert st == 201
        race_pid = proj_race["id"]

        def race_nom(_i):
            return http_json(app_port, "POST", f"/api/v1/college/projects/{race_pid}/nominations",
                             col_admin_tok, {"studentUserId": student_id, "remarks": "Concurrent race"})[0]

        with concurrent.futures.ThreadPoolExecutor(max_workers=4) as pool:
            proj_race_statuses = sorted(pool.map(race_nom, range(4)))
        assert proj_race_statuses == [201, 409, 409, 409], f"Unexpected project race: {proj_race_statuses}"

        # Assert logs contain zero secret values
        app_log_text = (WORK / "app.log").read_text(encoding="utf-8", errors="replace")
        assert key_secret not in app_log_text and webhook_secret not in app_log_text

        print(json.dumps({
            "mysqlVersion": version,
            "flywayVersion": v17_row[0],
            "tables": int(v17_row[7]),
            "liveKeyRejectedAtStartup": True,
            "unconfiguredWebhookStatus": st_wh,
            "bookingPaymentVerified": True,
            "webhookBookingAndSubVerified": True,
            "subscriptionCollegeAndIndustryActive": True,
            "freeBookingToCertificatePassed": True,
            "v16ConcurrentNominationStatuses": proj_race_statuses,
            "verification": "PASSED",
        }))
    finally:
        stop_proc(app_proc)
        stop_proc(unconf_proc)
        stop_proc(live_proc)
        stop_mysql(mysql_proc, mysql_port)
        stub.close()
        shutil.rmtree(WORK, ignore_errors=True)


if __name__ == "__main__":
    main()
