"""Phase 13.4 isolated MySQL 9.7.4 + Spring Boot verification for V18 Student Emergency Contact & Safety Consent."""
import base64
import hashlib
import http.client
import json
import os
from pathlib import Path
import secrets
import shutil
import socket
import subprocess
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

WORK = ROOT / ".cache" / ("student-v18-test-" + secrets.token_hex(6))
SCHEMA = "railway_v18_verify"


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


def wait_for_health(app_port: int, proc: subprocess.Popen):
    for _ in range(120):
        if proc.poll() is not None:
            err_tail = ""
            if (WORK / "backend.err.log").exists():
                err_tail = "\n".join(
                    (WORK / "backend.err.log").read_text(encoding="utf-8", errors="replace").splitlines()[-30:]
                )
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


def http_json(port: int, method: str, path: str, token: str | None = None, payload=None):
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
    resp_headers = {k.lower(): v for k, v in resp.getheaders()}
    conn.close()
    parsed = json.loads(raw.decode("utf-8")) if raw else None
    return resp.status, parsed, resp_headers


def login(port: int, email: str, password: str) -> tuple[str, int]:
    st, body, _ = http_json(port, "POST", "/api/v1/auth/login", payload={"email": email, "password": password})
    assert st == 200, f"Login failed with HTTP {st}"
    return body["accessToken"], int(body["account"]["id"])


def stop_processes(app_proc, mysql_proc, mysql_port: int):
    if app_proc is not None and app_proc.poll() is None:
        app_proc.terminate()
        try:
            app_proc.wait(timeout=15)
        except subprocess.TimeoutExpired:
            app_proc.kill()
    if mysql_proc is not None:
        try:
            subprocess.run(
                [str(MYSQL_BIN / "mysqladmin.exe"), "--no-defaults", "--protocol=TCP",
                 "-h127.0.0.1", f"-P{mysql_port}", "-uroot", "shutdown"],
                check=False, capture_output=True, timeout=15,
            )
        finally:
            if mysql_proc.poll() is None:
                mysql_proc.terminate()
                try:
                    mysql_proc.wait(timeout=15)
                except subprocess.TimeoutExpired:
                    mysql_proc.kill()


def resolve_jar_path() -> Path:
    env_jar = os.environ.get("EXPOSYNC_VERIFICATION_JAR")
    if env_jar and Path(env_jar).exists():
        return Path(env_jar)
    default_jar = ROOT / "backend" / "target" / "exposync-0.1.0.jar"
    if default_jar.exists():
        return default_jar
    raise FileNotFoundError("Set EXPOSYNC_VERIFICATION_JAR to a packaged exposync-0.1.0.jar")


def main():
    assert BACKUP_SQL.exists(), "Production backup SQL file is missing"
    actual_sha = sha256_file(BACKUP_SQL)
    assert actual_sha == EXPECTED_BACKUP_SHA256, f"Backup SHA-256 mismatch: {actual_sha}"
    assert CREDS_FILE.exists(), "Demo credentials file is missing"
    raw_creds = json.loads(CREDS_FILE.read_text(encoding="utf-8"))
    if isinstance(raw_creds, dict) and isinstance(raw_creds.get("accounts"), list):
        creds = {item["email"]: item["password"] for item in raw_creds["accounts"]}
    else:
        creds = raw_creds
    jar_path = resolve_jar_path()

    WORK.mkdir(parents=True, exist_ok=True)
    data_dir = WORK / "mysql-data"
    data_dir.mkdir(parents=True, exist_ok=True)
    mysql_port = free_port()
    app_port = free_port()
    mysql_proc = None
    app_proc = None

    fictional_name_1 = "Jordan Vance"
    fictional_phone_1 = "+1 555 010 9988"
    fictional_name_2 = "Morgan Vance"
    fictional_phone_2 = "+1-555-010-7744"

    try:
        init_res = subprocess.run(
            [str(MYSQL_BIN / "mysqld.exe"), "--no-defaults", "--initialize-insecure", f"--datadir={data_dir}"],
            capture_output=True, text=True, timeout=120,
        )
        assert init_res.returncode == 0, f"mysqld initialize failed: {init_res.stderr}"

        mysql_proc = subprocess.Popen(
            [
                str(MYSQL_BIN / "mysqld.exe"),
                "--no-defaults",
                f"--datadir={data_dir}",
                "--bind-address=127.0.0.1",
                f"--port={mysql_port}",
                "--mysqlx=0",
            ],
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
        assert version.startswith("9.7.4"), f"Expected MySQL 9.7.4, got {version}"

        restore_backup(mysql_port, SCHEMA, BACKUP_SQL)
        pre_tables = int(run_sql(mysql_port, f"SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='{SCHEMA}';"))
        assert pre_tables == 58, f"Expected 58 restored tables, got {pre_tables}"

        clean_env = {}
        for k, v in os.environ.items():
            if not any(k.startswith(p) for p in (
                "SPRING_", "MYSQL", "DATABASE_", "JWT_", "RAZORPAY_", "EXPOSYNC_", "GOOGLE_", "PORT", "RAILWAY_"
            )):
                clean_env[k] = v

        jwt_secret = base64.b64encode(secrets.token_bytes(32)).decode()
        clean_env.update({
            "SPRING_PROFILES_ACTIVE": "mysql",
            "PORT": str(app_port),
            "SERVER_ADDRESS": "127.0.0.1",
            "EXPOSYNC_DB_URL": f"jdbc:mysql://127.0.0.1:{mysql_port}/{SCHEMA}?useSSL=false&allowPublicKeyRetrieval=true",
            "EXPOSYNC_DB_USERNAME": "root",
            "EXPOSYNC_DB_PASSWORD": "",
            "EXPOSYNC_FLYWAY_USERNAME": "root",
            "EXPOSYNC_FLYWAY_PASSWORD": "",
            "EXPOSYNC_JWT_SECRET": jwt_secret,
            "EXPOSYNC_EMAIL_MODE": "disabled",
            "EXPOSYNC_COOKIE_SECURE": "false",
            "EXPOSYNC_GOOGLE_ENABLED": "false",
            "EXPOSYNC_RAZORPAY_ENABLED": "false",
            "EXPOSYNC_PUBLIC_VERIFY_BASE_URL": "http://localhost:5173/verify-certificate",
        })

        app_proc = subprocess.Popen(
            [str(JAVA_EXE), "-jar", str(jar_path), f"--server.port={app_port}", "--server.address=127.0.0.1"],
            env=clean_env,
            cwd=str(WORK),
            stdout=(WORK / "backend.out.log").open("w", encoding="utf-8"),
            stderr=(WORK / "backend.err.log").open("w", encoding="utf-8"),
        )
        wait_for_health(app_port, app_proc)

        # 1. Verify Flyway V16-V18 applied cleanly and baseline rows preserved
        v18_row = run_sql(
            mysql_port,
            "SELECT MAX(CAST(version AS UNSIGNED)), SUM(success=1), SUM(success=0), "
            "(SELECT COUNT(*) FROM users), (SELECT COUNT(*) FROM organizations), "
            "(SELECT COUNT(*) FROM subscription_plans), (SELECT COUNT(*) FROM organization_verification_documents), "
            "(SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE()) "
            "FROM flyway_schema_history;",
            database=SCHEMA,
        ).split("\t")
        assert v18_row[0] == "18" and v18_row[1] == "18" and v18_row[2] == "0", f"Flyway mismatch: {v18_row}"
        assert v18_row[3:7] == ["7", "2", "4", "5"], f"Baseline records altered: {v18_row}"
        assert int(v18_row[7]) == 70, f"Expected 70 tables after V18, got {v18_row[7]}"

        # 2. Authenticate demonstration users
        student_tok, student_id = login(app_port, "student@exposync.example", creds["student@exposync.example"])
        col_admin_tok, _ = login(app_port, "college.admin@exposync.example", creds["college.admin@exposync.example"])
        faculty_tok, _ = login(app_port, "faculty@exposync.example", creds["faculty@exposync.example"])
        ind_admin_tok, _ = login(app_port, "industry.admin@exposync.example", creds["industry.admin@exposync.example"])
        mentor_tok, _ = login(app_port, "mentor@exposync.example", creds["mentor@exposync.example"])

        # 3. Initial profile returns null emergencyContact & null safetyConsent (no fabricated data)
        st, prof0, prof0_hdrs = http_json(app_port, "GET", "/api/v1/student/profile", token=student_tok)
        assert st == 200 and prof0_hdrs.get("cache-control") == "no-store", f"GET profile unexpected: {st}"
        assert prof0["studentId"] == student_id
        assert prof0["emergencyContact"] is None
        assert prof0["safetyConsent"] is None

        # 4. Unauthenticated + wrong-role access controls
        for method, path, body in [
            ("PUT", "/api/v1/student/emergency-contact", {"contactName": "X Y", "relationship": "Parent", "phone": "+1 555 010 9988"}),
            ("POST", "/api/v1/student/safety-consent", {"policyVersion": "2026-v1", "accepted": True}),
            ("PUT", "/api/v1/student/safety-consent", {"policyVersion": "2026-v1", "accepted": False}),
        ]:
            st_unauth, _, _ = http_json(app_port, method, path, payload=body)
            assert st_unauth == 401, f"Expected 401 unauthenticated for {method} {path}, got {st_unauth}"
            for role_tok in (col_admin_tok, faculty_tok, ind_admin_tok, mentor_tok):
                st_forb, _, _ = http_json(app_port, method, path, token=role_tok, payload=body)
                assert st_forb == 403, f"Expected 403 forbidden for {method} {path}, got {st_forb}"

        # 5. Validation rejections
        for bad_contact in [
            {"contactName": "   ", "relationship": "Parent", "phone": "+1 555 010 9988"},
            {"contactName": "J", "relationship": "Parent", "phone": "+1 555 010 9988"},
            {"contactName": fictional_name_1, "relationship": "P", "phone": "+1 555 010 9988"},
            {"contactName": fictional_name_1, "relationship": "Parent", "phone": "12345"},
            {"contactName": fictional_name_1, "relationship": "Parent", "phone": "not-a-phone"},
            {"contactName": fictional_name_1, "relationship": "Parent", "phone": "+1234567890123456"},
        ]:
            st_bad, _, _ = http_json(app_port, "PUT", "/api/v1/student/emergency-contact", token=student_tok, payload=bad_contact)
            assert st_bad == 400, f"Expected 400 for invalid emergency contact {bad_contact}, got {st_bad}"

        for bad_consent in [
            {"policyVersion": "2026-v1", "accepted": None},
            {"policyVersion": "   ", "accepted": True},
            {"policyVersion": "2026 v1!", "accepted": True},
        ]:
            st_bad, _, _ = http_json(app_port, "POST", "/api/v1/student/safety-consent", token=student_tok, payload=bad_consent)
            assert st_bad == 400, f"Expected 400 for invalid safety consent {bad_consent}, got {st_bad}"

        # 6. Emergency contact create + normalize + retrieve + update (ignoring extra studentId)
        st, ec1, ec1_hdrs = http_json(
            app_port,
            "PUT",
            "/api/v1/student/emergency-contact",
            token=student_tok,
            payload={
                "studentId": 999,
                "contactName": f"  {fictional_name_1}  ",
                "relationship": "  Guardian  ",
                "phone": "  +1  555   010 9988  ",
            },
        )
        assert st == 200 and ec1_hdrs.get("cache-control") == "no-store", f"Save contact failed: {st}"
        assert ec1["id"] is not None and ec1["contactName"] == fictional_name_1
        assert ec1["relationship"] == "Guardian" and ec1["phone"] == fictional_phone_1

        st, prof1, _ = http_json(app_port, "GET", "/api/v1/student/profile", token=student_tok)
        assert st == 200 and prof1["emergencyContact"] == ec1 and prof1["safetyConsent"] is None

        st, ec2, _ = http_json(
            app_port,
            "PUT",
            "/api/v1/student/emergency-contact",
            token=student_tok,
            payload={
                "contactName": fictional_name_2,
                "relationship": "Sibling",
                "phone": fictional_phone_2,
            },
        )
        assert st == 200 and ec2["id"] == ec1["id"]
        assert ec2["contactName"] == fictional_name_2 and ec2["relationship"] == "Sibling" and ec2["phone"] == fictional_phone_2

        # 7. Safety consent explicit accept -> withdraw -> re-accept with server timestamps
        st, sc1, sc1_hdrs = http_json(
            app_port,
            "POST",
            "/api/v1/student/safety-consent",
            token=student_tok,
            payload={
                "policyVersion": "2026-v1",
                "accepted": True,
                "acceptedAt": "1999-01-01 00:00:00",
            },
        )
        assert st == 200 and sc1_hdrs.get("cache-control") == "no-store", f"Consent accept failed: {st}"
        assert sc1["policyVersion"] == "2026-v1" and sc1["accepted"] is True
        assert sc1["acceptedAt"] is not None and not str(sc1["acceptedAt"]).startswith("1999-")

        st, prof2, _ = http_json(app_port, "GET", "/api/v1/student/profile", token=student_tok)
        assert st == 200 and prof2["emergencyContact"] == ec2 and prof2["safetyConsent"] == sc1

        st, sc2, _ = http_json(
            app_port,
            "PUT",
            "/api/v1/student/safety-consent",
            token=student_tok,
            payload={"policyVersion": "2026-v1", "accepted": False},
        )
        assert st == 200 and sc2 == {"policyVersion": "2026-v1", "accepted": False, "acceptedAt": None}

        st, prof3, _ = http_json(app_port, "GET", "/api/v1/student/profile", token=student_tok)
        assert st == 200 and prof3["safetyConsent"] == {"policyVersion": "2026-v1", "accepted": False, "acceptedAt": None}

        st, sc3, _ = http_json(
            app_port,
            "POST",
            "/api/v1/student/safety-consent",
            token=student_tok,
            payload={"policyVersion": "2026-v2", "accepted": True},
        )
        assert st == 200 and sc3["policyVersion"] == "2026-v2" and sc3["accepted"] is True and sc3["acceptedAt"] is not None

        event_count = run_sql(
            mysql_port,
            f"SELECT COUNT(*) FROM student_safety_consent_events WHERE student_user_id={student_id};",
            database=SCHEMA,
        )
        assert event_count == "3", f"Expected 3 consent history events, got {event_count}"

        # 8. Privacy checks: no PII in college_audit_events, unrelated org endpoints, or backend logs
        audit_rows = run_sql(
            mysql_port,
            f"SELECT action, IFNULL(details, '') FROM college_audit_events WHERE actor_id={student_id} ORDER BY id;",
            database=SCHEMA,
        )
        for pii in (fictional_name_1, fictional_phone_1, fictional_name_2, fictional_phone_2):
            assert pii not in audit_rows, f"PII leaked into college_audit_events"

        for role_tok, endpoint in [
            (col_admin_tok, "/api/v1/college/students"),
            (faculty_tok, "/api/v1/college/overview"),
            (ind_admin_tok, "/api/v1/industry/overview"),
            (student_tok, "/api/v1/student/passport"),
        ]:
            st_other, body_other, _ = http_json(app_port, "GET", endpoint, token=role_tok)
            if st_other == 200 and body_other is not None:
                serialized = json.dumps(body_other)
                for pii in (fictional_name_1, fictional_phone_1, fictional_name_2, fictional_phone_2):
                    assert pii not in serialized, f"Emergency contact leaked via {endpoint}"

        for log_name in ("backend.out.log", "backend.err.log"):
            log_text = (WORK / log_name).read_text(encoding="utf-8", errors="replace")
            for pii in (fictional_name_1, fictional_phone_1, fictional_name_2, fictional_phone_2):
                assert pii not in log_text, f"PII leaked into {log_name}"

        print("VERIFY_V18_STATUS=PASSED")
        print(f"FLYWAY_MAX={v18_row[0]} FLYWAY_OK={v18_row[1]} TABLES={v18_row[7]}")
        print(f"CONSENT_HISTORY_EVENTS={event_count} PRIVACY_CHECKS=PASSED")
    finally:
        stop_processes(app_proc, mysql_proc, mysql_port)
        shutil.rmtree(WORK, ignore_errors=True)


if __name__ == "__main__":
    main()
