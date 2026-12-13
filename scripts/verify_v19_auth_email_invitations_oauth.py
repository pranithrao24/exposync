"""Phase 13.6 isolated MySQL 9.7.4 verification for Email Verification, Staff Invitations & Google OAuth readiness."""
import base64
import hashlib
import http.client
import json
import os
from pathlib import Path
import re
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

WORK = ROOT / ".cache" / ("auth-v19-test-" + secrets.token_hex(6))
SCHEMA = "railway_v19_auth_verify"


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


class SmtpCaptureSink:
    """Loopback-only, non-relaying SMTP capture sink for isolated testing (no external mail delivered)."""

    def __init__(self, port: int):
        self.stopping = threading.Event()
        self.listener = socket.socket()
        self.listener.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        self.listener.bind(("127.0.0.1", port))
        self.listener.listen()
        self.listener.settimeout(0.25)
        self.messages: list[tuple[str, str]] = []
        self.lock = threading.Lock()
        self.thread = threading.Thread(target=self._serve, daemon=True)

    def start(self):
        self.thread.start()

    def close(self):
        self.stopping.set()
        try:
            self.listener.close()
        except OSError:
            pass
        self.thread.join(timeout=3)

    def count(self) -> int:
        with self.lock:
            return len(self.messages)

    def wait_for_token_to(self, recipient: str, start_index: int = 0, timeout: float = 10.0) -> str:
        deadline = time.time() + timeout
        target = recipient.lower()
        while time.time() < deadline:
            with self.lock:
                for rcpt, body in self.messages[start_index:]:
                    if target in rcpt.lower() or target in body.lower():
                        m = re.search(r"#token=([A-Za-z0-9_-]{43})", body)
                        if m:
                            return m.group(1)
            time.sleep(0.15)
        raise TimeoutError(f"Did not receive captured SMTP token for {recipient}")

    def _serve(self):
        while not self.stopping.is_set():
            try:
                conn, _ = self.listener.accept()
            except socket.timeout:
                continue
            except OSError:
                break
            with conn:
                conn.settimeout(3)
                conn.sendall(b"220 localhost ESMTP\r\n")
                rcpt = ""
                in_data = False
                data_buf = []
                while not self.stopping.is_set():
                    try:
                        chunk = conn.recv(4096)
                    except OSError:
                        break
                    if not chunk:
                        break
                    text = chunk.decode("utf-8", errors="ignore")
                    if in_data:
                        data_buf.append(text)
                        joined = "".join(data_buf)
                        if "\r\n.\r\n" in joined or joined.endswith(".\r\n") or "\n.\n" in joined:
                            in_data = False
                            with self.lock:
                                self.messages.append((rcpt, joined))
                            data_buf.clear()
                            conn.sendall(b"250 OK\r\n")
                        continue
                    for line in text.splitlines():
                        up = line.strip().upper()
                        if up.startswith("RCPT TO:"):
                            rcpt = line.split(":", 1)[1].strip(" <>")
                            conn.sendall(b"250 OK\r\n")
                        elif up == "DATA":
                            in_data = True
                            data_buf.clear()
                            conn.sendall(b"354 End data with <CR><LF>.<CR><LF>\r\n")
                        elif up.startswith("QUIT"):
                            conn.sendall(b"221 Bye\r\n")
                            break
                        else:
                            conn.sendall(b"250 OK\r\n")


def run_sql(mysql_port: int, statement: str, database: str | None = None) -> str:
    cmd = [
        str(MYSQL_BIN / "mysql.exe"), "--no-defaults", "--protocol=TCP",
        "-h127.0.0.1", f"-P{mysql_port}", "-uroot", "-N", "-B",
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
        str(MYSQL_BIN / "mysql.exe"), "--no-defaults", "--protocol=TCP",
        "-h127.0.0.1", f"-P{mysql_port}", "-uroot", schema,
    ]
    with sql_path.open("rb") as f:
        res = subprocess.run(cmd, stdin=f, capture_output=True, timeout=120)
    if res.returncode != 0:
        raise RuntimeError(f"Backup restore failed ({res.returncode}): {res.stderr.decode(errors='replace')}")


def wait_for_health(app_port: int, proc: subprocess.Popen, log_path: Path):
    for _ in range(120):
        if proc.poll() is not None:
            tail = "\n".join(log_path.read_text(encoding="utf-8", errors="replace").splitlines()[-30:]) if log_path.exists() else ""
            raise RuntimeError(f"Backend exited early ({proc.returncode})\n{tail}")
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


def http_req(port: int, method: str, path: str, token: str | None = None, payload=None):
    headers = {"Accept": "application/json", "X-ExpoSync-Auth": "1"}
    body = None
    if token:
        headers["Authorization"] = f"Bearer {token}"
    if payload is not None:
        headers["Content-Type"] = "application/json"
        body = json.dumps(payload).encode("utf-8")
    conn = http.client.HTTPConnection("127.0.0.1", port, timeout=15)
    conn.request(method, path, body=body, headers=headers)
    resp = conn.getresponse()
    raw = resp.read()
    conn.close()
    parsed = json.loads(raw.decode("utf-8")) if raw and "json" in (resp.getheader("content-type", "")) else None
    return resp.status, parsed


def login(port: int, email: str, password: str) -> tuple[int, dict | None]:
    return http_req(port, "POST", "/api/v1/auth/login", payload={"email": email, "password": password})


def stop_proc(proc):
    if proc is not None and proc.poll() is None:
        proc.terminate()
        try:
            proc.wait(timeout=15)
        except subprocess.TimeoutExpired:
            proc.kill()


def resolve_jar_path() -> Path:
    env_jar = os.environ.get("EXPOSYNC_VERIFICATION_JAR")
    if env_jar and Path(env_jar).exists():
        return Path(env_jar)
    default_jar = ROOT / "backend" / "target" / "exposync-0.1.0.jar"
    if default_jar.exists():
        return default_jar
    raise FileNotFoundError("Set EXPOSYNC_VERIFICATION_JAR to a packaged exposync-0.1.0.jar")


def clean_base_env():
    env = {}
    for k, v in os.environ.items():
        if not any(k.startswith(p) for p in (
            "SPRING_", "MYSQL", "DATABASE_", "JWT_", "RAZORPAY_", "EXPOSYNC_", "GOOGLE_", "PORT", "RAILWAY_"
        )):
            env[k] = v
    return env


def main():
    assert BACKUP_SQL.exists() and sha256_file(BACKUP_SQL) == EXPECTED_BACKUP_SHA256
    assert CREDS_FILE.exists()
    raw_creds = json.loads(CREDS_FILE.read_text(encoding="utf-8"))
    creds = {item["email"]: item["password"] for item in raw_creds["accounts"]} if isinstance(raw_creds.get("accounts"), list) else raw_creds
    jar_path = resolve_jar_path()

    WORK.mkdir(parents=True, exist_ok=True)
    data_dir = WORK / "mysql-data"
    data_dir.mkdir(parents=True, exist_ok=True)
    mysql_port = free_port()
    app_port = free_port()
    smtp_port = free_port()
    mysql_proc = None
    app_proc = None
    smtp = SmtpCaptureSink(smtp_port)

    try:
        smtp.start()
        subprocess.run(
            [str(MYSQL_BIN / "mysqld.exe"), "--no-defaults", "--initialize-insecure", f"--datadir={data_dir}"],
            check=True, capture_output=True, text=True, timeout=120,
        )
        mysql_proc = subprocess.Popen(
            [str(MYSQL_BIN / "mysqld.exe"), "--no-defaults", f"--datadir={data_dir}",
             "--bind-address=127.0.0.1", f"--port={mysql_port}", "--mysqlx=0"],
            stdout=(WORK / "mysqld.out.log").open("w", encoding="utf-8"),
            stderr=(WORK / "mysqld.err.log").open("w", encoding="utf-8"),
        )
        for _ in range(80):
            try:
                if run_sql(mysql_port, "SELECT VERSION();").startswith("9.7.4"):
                    break
            except Exception:
                time.sleep(0.25)

        restore_backup(mysql_port, SCHEMA, BACKUP_SQL)
        jwt_secret = base64.b64encode(secrets.token_bytes(32)).decode()

        # Phase A: Development SMTP capture + disabled Google OAuth verification
        dev_env = clean_base_env()
        dev_env.update({
            "SPRING_PROFILES_ACTIVE": "dev,mysql",
            "PORT": str(app_port),
            "SERVER_ADDRESS": "127.0.0.1",
            "EXPOSYNC_DB_URL": f"jdbc:mysql://127.0.0.1:{mysql_port}/{SCHEMA}?useSSL=false&allowPublicKeyRetrieval=true",
            "EXPOSYNC_DB_USERNAME": "root",
            "EXPOSYNC_DB_PASSWORD": "",
            "EXPOSYNC_FLYWAY_USERNAME": "root",
            "EXPOSYNC_FLYWAY_PASSWORD": "",
            "EXPOSYNC_JWT_SECRET": jwt_secret,
            "EXPOSYNC_EMAIL_MODE": "development",
            "EXPOSYNC_SMTP_HOST": "127.0.0.1",
            "EXPOSYNC_SMTP_PORT": str(smtp_port),
            "EXPOSYNC_SMTP_FROM": "verification@exposync.test",
            "EXPOSYNC_EMAIL_VERIFY_URL": "http://localhost:5173/verify-email",
            "EXPOSYNC_COOKIE_SECURE": "false",
            "EXPOSYNC_RAZORPAY_ENABLED": "false",
            "EXPOSYNC_PUBLIC_VERIFY_BASE_URL": "http://localhost:5173/verify-certificate",
        })
        err_log = WORK / "backend-dev.err.log"
        out_log = WORK / "backend-dev.out.log"
        app_proc = subprocess.Popen(
            [str(JAVA_EXE), "-jar", str(jar_path), f"--server.port={app_port}", "--server.address=127.0.0.1"],
            env=dev_env, cwd=str(WORK), stdout=out_log.open("w", encoding="utf-8"), stderr=err_log.open("w", encoding="utf-8"),
        )
        wait_for_health(app_port, app_proc, err_log)

        v19_row = run_sql(
            mysql_port,
            "SELECT MAX(CAST(version AS UNSIGNED)), SUM(success=1), SUM(success=0), "
            "(SELECT COUNT(*) FROM users), (SELECT COUNT(*) FROM organizations), "
            "(SELECT COUNT(*) FROM subscription_plans), (SELECT COUNT(*) FROM organization_verification_documents), "
            "(SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE()) "
            "FROM flyway_schema_history;",
            database=SCHEMA,
        ).split("\t")
        assert v19_row[0] == "19" and v19_row[1] == "19" and v19_row[2] == "0"
        assert v19_row[3:7] == ["7", "2", "4", "5"] and int(v19_row[7]) == 71

        # Disabled Google OAuth checks
        st, g_status = http_req(app_port, "GET", "/api/v1/auth/google/status")
        assert st == 200 and g_status["enabled"] is False
        st, _ = http_req(app_port, "POST", "/api/v1/auth/google/login/start")
        assert st == 503

        # 1. Student registration -> captured email verification -> pending approval check -> college approval -> login
        stu_email = f"verify.student.{secrets.token_hex(4)}@exposync.example"
        stu_pass = "SynthStuPass#" + secrets.token_hex(6)
        st, _ = http_req(app_port, "POST", "/api/v1/auth/register/student", payload={
            "displayName": "Synthetic Verify Student",
            "email": stu_email,
            "password": stu_pass,
            "collegeId": 1,
        })
        assert st == 202
        stu_token = smtp.wait_for_token_to(stu_email)
        msg_count_after_reg = smtp.count()

        # Cooldown blocks immediate duplicate resend email (<60s), while HTTP still returns generic 202
        st, _ = http_req(app_port, "POST", "/api/v1/auth/email/resend", payload={"email": stu_email})
        assert st == 202
        time.sleep(0.5)
        assert smtp.count() == msg_count_after_reg

        # Confirm token works once, invalid token rejected, replay rejected, login STILL blocked pending college approval
        st, _ = http_req(app_port, "POST", "/api/v1/auth/email/verify", payload={"token": "bad_token"})
        assert st == 400, f"Expected 400 for bad token, got {st}"
        st, _ = http_req(app_port, "POST", "/api/v1/auth/email/verify", payload={"token": stu_token})
        assert st == 204, f"Expected 204 for email verify, got {st} (tokLen={len(stu_token)})"
        st, _ = http_req(app_port, "POST", "/api/v1/auth/email/verify", payload={"token": stu_token})
        assert st == 400, f"Expected 400 on replay verify, got {st}"
        st_login, _ = login(app_port, stu_email, stu_pass)
        assert st_login == 401, "Email verification must NOT bypass mandatory college approval"

        new_stu_id = int(run_sql(mysql_port, f"SELECT id FROM users WHERE email_normalized='{stu_email}';", database=SCHEMA))
        _, col_login = login(app_port, "college.admin@exposync.example", creds["college.admin@exposync.example"])
        col_tok = col_login["accessToken"]
        st, _ = http_req(app_port, "POST", f"/api/v1/verification/students/{new_stu_id}/approve", col_tok, {"identityAndEmailVerified": True})
        assert st == 204, f"Expected 204 approve, got {st}"
        st_login_ok, _ = login(app_port, stu_email, stu_pass)
        assert st_login_ok == 200, f"Expected 200 post-approval login, got {st_login_ok}"

        # 2. Faculty coordinator invitation workflow (SMTP capture, hash-only DB, single-use, replay rejected)
        fac_email = f"verify.faculty.{secrets.token_hex(4)}@exposync.example"
        fac_pass = "SynthFacPass#" + secrets.token_hex(6)
        idx_before = smtp.count()
        st, _ = http_req(app_port, "POST", "/api/v1/college/coordinators", col_tok, {
            "displayName": "Synthetic Coordinator",
            "email": fac_email,
            "departmentId": 1,
        })
        assert st == 202, f"Expected 202 faculty invite, got {st}"
        fac_token = smtp.wait_for_token_to(fac_email, idx_before)

        # Duplicate invite blocked (409)
        st, _ = http_req(app_port, "POST", "/api/v1/college/coordinators", col_tok, {
            "displayName": "Dup Coordinator", "email": fac_email, "departmentId": 1,
        })
        assert st == 409
        # Hash-only digest stored
        fac_digest = run_sql(mysql_port, f"SELECT token_digest FROM college_faculty_invitations WHERE email_normalized='{fac_email}';", database=SCHEMA)
        assert fac_digest != fac_token and len(fac_digest) == 64

        st, _ = http_req(app_port, "POST", "/api/v1/auth/faculty-invitations/accept", payload={"token": fac_token, "password": fac_pass})
        assert st == 204
        st, _ = http_req(app_port, "POST", "/api/v1/auth/faculty-invitations/accept", payload={"token": fac_token, "password": fac_pass})
        assert st == 400
        st_fac_login, fac_body = login(app_port, fac_email, fac_pass)
        assert st_fac_login == 200 and "FACULTY_COORDINATOR" in fac_body["account"]["roles"]

        # 3. Industry staff invitation workflows (SUPERVISOR, MENTOR, revoke, reject INDUSTRY_ADMIN escalation)
        _, ind_login = login(app_port, "industry.admin@exposync.example", creds["industry.admin@exposync.example"])
        ind_tok = ind_login["accessToken"]

        st, _ = http_req(app_port, "POST", "/api/v1/industry/staff", ind_tok, {
            "displayName": "Illegal Escalation", "email": "bad.admin@exposync.example", "role": "INDUSTRY_ADMIN",
        })
        assert st == 400, f"Expected 400 role escalation reject, got {st}"

        sup_email = f"verify.sup.{secrets.token_hex(4)}@exposync.example"
        sup_pass = "SynthSupPass#" + secrets.token_hex(6)
        idx_before = smtp.count()
        st, _ = http_req(app_port, "POST", "/api/v1/industry/staff", ind_tok, {
            "displayName": "Synthetic Supervisor", "email": sup_email, "role": "INDUSTRY_SUPERVISOR",
        })
        assert st == 202, f"Expected 202 supervisor invite, got {st}"
        sup_token = smtp.wait_for_token_to(sup_email, idx_before)
        st, _ = http_req(app_port, "POST", "/api/v1/auth/industry-invitations/accept", payload={"token": sup_token, "password": sup_pass})
        assert st == 204
        st, _ = http_req(app_port, "POST", "/api/v1/auth/industry-invitations/accept", payload={"token": sup_token, "password": sup_pass})
        assert st == 400
        st_sup, sup_body = login(app_port, sup_email, sup_pass)
        assert st_sup == 200 and "INDUSTRY_SUPERVISOR" in sup_body["account"]["roles"]

        men_email = f"verify.men.{secrets.token_hex(4)}@exposync.example"
        men_pass = "SynthMenPass#" + secrets.token_hex(6)
        idx_before = smtp.count()
        st, _ = http_req(app_port, "POST", "/api/v1/industry/staff", ind_tok, {
            "displayName": "Synthetic Mentor", "email": men_email, "role": "INDUSTRY_MENTOR",
        })
        assert st == 202, f"Expected 202 mentor invite, got {st}"
        men_token = smtp.wait_for_token_to(men_email, idx_before)
        st, _ = http_req(app_port, "POST", "/api/v1/auth/industry-invitations/accept", payload={"token": men_token, "password": men_pass})
        assert st == 204
        st_men, men_body = login(app_port, men_email, men_pass)
        assert st_men == 200 and "INDUSTRY_MENTOR" in men_body["account"]["roles"]

        # Revoke test
        rev_email = f"verify.rev.{secrets.token_hex(4)}@exposync.example"
        idx_before = smtp.count()
        st, _ = http_req(app_port, "POST", "/api/v1/industry/staff", ind_tok, {
            "displayName": "Revoked Candidate", "email": rev_email, "role": "INDUSTRY_MENTOR",
        })
        assert st == 202
        rev_token = smtp.wait_for_token_to(rev_email, idx_before)
        rev_inv_id = int(run_sql(mysql_port, f"SELECT id FROM industry_staff_invitations WHERE email_normalized='{rev_email}';", database=SCHEMA))
        st, _ = http_req(app_port, "POST", f"/api/v1/industry/invitations/{rev_inv_id}/revoke", ind_tok)
        assert st == 204, f"Expected 204 revoke, got {st}"
        st, _ = http_req(app_port, "POST", "/api/v1/auth/industry-invitations/accept", payload={"token": rev_token, "password": "ValidPassword#123"})
        assert st == 400

        stop_proc(app_proc)
        app_proc = None

        # Phase B: Disabled email + production profile without Google OAuth -> verify safe startup & 503 on invites
        prod_port = free_port()
        prod_env = clean_base_env()
        prod_env.update({
            "SPRING_PROFILES_ACTIVE": "mysql",
            "PORT": str(prod_port),
            "SERVER_ADDRESS": "127.0.0.1",
            "EXPOSYNC_DB_URL": f"jdbc:mysql://127.0.0.1:{mysql_port}/{SCHEMA}?useSSL=false&allowPublicKeyRetrieval=true",
            "EXPOSYNC_DB_USERNAME": "root",
            "EXPOSYNC_DB_PASSWORD": "",
            "EXPOSYNC_FLYWAY_USERNAME": "root",
            "EXPOSYNC_FLYWAY_PASSWORD": "",
            "EXPOSYNC_JWT_SECRET": jwt_secret,
            "EXPOSYNC_EMAIL_MODE": "disabled",
            "EXPOSYNC_COOKIE_SECURE": "false",
            "EXPOSYNC_RAZORPAY_ENABLED": "false",
            "EXPOSYNC_PUBLIC_VERIFY_BASE_URL": "https://exposync.example/verify-certificate",
        })
        prod_err = WORK / "backend-prod.err.log"
        prod_out = WORK / "backend-prod.out.log"
        app_proc = subprocess.Popen(
            [str(JAVA_EXE), "-jar", str(jar_path), f"--server.port={prod_port}", "--server.address=127.0.0.1"],
            env=prod_env, cwd=str(WORK), stdout=prod_out.open("w", encoding="utf-8"), stderr=prod_err.open("w", encoding="utf-8"),
        )
        wait_for_health(prod_port, app_proc, prod_err)
        st, g_prod = http_req(prod_port, "GET", "/api/v1/auth/google/status")
        assert st == 200 and g_prod["enabled"] is False
        _, col_prod_login = login(prod_port, "college.admin@exposync.example", creds["college.admin@exposync.example"])
        st_503, _ = http_req(prod_port, "POST", "/api/v1/college/coordinators", col_prod_login["accessToken"], {
            "displayName": "Disabled Mail Test", "email": "disabled.test@exposync.example", "departmentId": 1,
        })
        assert st_503 == 503
        stop_proc(app_proc)
        app_proc = None

        # Phase C: Partial Google config fails fast cleanly
        bad_env = dict(prod_env)
        bad_env["EXPOSYNC_GOOGLE_CLIENT_ID"] = "partial-client-id-only"
        bad_res = subprocess.run(
            [str(JAVA_EXE), "-jar", str(jar_path), f"--server.port={free_port()}", "--server.address=127.0.0.1"],
            env=bad_env, cwd=str(WORK), capture_output=True, text=True, timeout=30,
        )
        assert bad_res.returncode != 0, "Partial Google OAuth configuration must fail fast"

        # Confirm zero raw tokens leaked in logs
        for lf in (out_log, err_log, prod_out, prod_err):
            txt = lf.read_text(encoding="utf-8", errors="replace")
            for tok in (stu_token, fac_token, sup_token, men_token, rev_token):
                assert tok not in txt

        print("VERIFY_V19_AUTH_STATUS=PASSED")
        print(f"FLYWAY_MAX={v19_row[0]} FLYWAY_OK={v19_row[1]} TABLES={v19_row[7]}")
        print("EMAIL_VERIFY=PASSED FACULTY_INVITE=PASSED INDUSTRY_INVITE=PASSED DISABLED_MODE=PASSED PARTIAL_OAUTH_FAILFAST=PASSED")
    finally:
        smtp.close()
        stop_proc(app_proc)
        if mysql_proc is not None:
            try:
                subprocess.run(
                    [str(MYSQL_BIN / "mysqladmin.exe"), "--no-defaults", "--protocol=TCP",
                     "-h127.0.0.1", f"-P{mysql_port}", "-uroot", "shutdown"],
                    check=False, capture_output=True, timeout=15,
                )
            finally:
                stop_proc(mysql_proc)
        shutil.rmtree(WORK, ignore_errors=True)


if __name__ == "__main__":
    main()
