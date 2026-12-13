"""Phase 13.1 isolated MySQL 9.7.4 + Spring Boot verification for V16 Live Industry Projects."""
import base64
import hashlib
import http.client
import io
import json
import os
from pathlib import Path
import secrets
import shutil
import socket
import struct
import subprocess
import time
import urllib.parse
import zlib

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

WORK = ROOT / ".cache" / ("project-v16-test-" + secrets.token_hex(6))
SCHEMA = "railway_v16_verify"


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
            out_tail = ""
            err_tail = ""
            if (WORK / "backend.out.log").exists():
                out_tail = "\n".join((WORK / "backend.out.log").read_text(encoding="utf-8", errors="replace").splitlines()[-30:])
            if (WORK / "backend.err.log").exists():
                err_tail = "\n".join((WORK / "backend.err.log").read_text(encoding="utf-8", errors="replace").splitlines()[-30:])
            raise RuntimeError(f"Backend exited early with code {proc.returncode}\nOUT:\n{out_tail}\nERR:\n{err_tail}")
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
    return resp.status, resp_headers, parsed


def http_raw(port: int, method: str, path: str, token: str | None = None):
    headers = {}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    conn = http.client.HTTPConnection("127.0.0.1", port, timeout=15)
    conn.request(method, path, headers=headers)
    resp = conn.getresponse()
    raw = resp.read()
    resp_headers = {k.lower(): v for k, v in resp.getheaders()}
    conn.close()
    return resp.status, resp_headers, raw


def http_multipart(port: int, path: str, token: str, fields: dict[str, str],
                   file_field: str | None, filename: str | None, content_type: str | None, file_bytes: bytes | None):
    boundary = "----ExpoSyncBoundary" + secrets.token_hex(8)
    buf = io.BytesIO()
    for k, v in fields.items():
        buf.write(f"--{boundary}\r\n".encode())
        buf.write(f'Content-Disposition: form-data; name="{k}"\r\n\r\n{v}\r\n'.encode("utf-8"))
    if file_field and filename and file_bytes is not None:
        buf.write(f"--{boundary}\r\n".encode())
        buf.write(f'Content-Disposition: form-data; name="{file_field}"; filename="{filename}"\r\n'.encode("utf-8"))
        buf.write(f"Content-Type: {content_type}\r\n\r\n".encode("utf-8"))
        buf.write(file_bytes)
        buf.write(b"\r\n")
    buf.write(f"--{boundary}--\r\n".encode())

    headers = {
        "Authorization": f"Bearer {token}",
        "Content-Type": f"multipart/form-data; boundary={boundary}",
        "Accept": "application/json",
    }
    conn = http.client.HTTPConnection("127.0.0.1", port, timeout=15)
    conn.request("POST", path, body=buf.getvalue(), headers=headers)
    resp = conn.getresponse()
    raw = resp.read()
    conn.close()
    parsed = json.loads(raw.decode("utf-8")) if raw else None
    return resp.status, parsed


def minimal_pdf_bytes() -> bytes:
    objects = [
        b"1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n",
        b"2 0 obj\n<< /Type /Pages /Kids [3 0 R] /Count 1 >>\nendobj\n",
        b"3 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 200 200] >>\nendobj\n",
    ]
    out = bytearray(b"%PDF-1.4\n")
    offsets = []
    for obj in objects:
        offsets.append(len(out))
        out.extend(obj)
    xref_start = len(out)
    out.extend(f"xref\n0 {len(objects) + 1}\n0000000000 65535 f \n".encode("ascii"))
    for off in offsets:
        out.extend(f"{off:010d} 00000 n \n".encode("ascii"))
    out.extend(f"trailer\n<< /Size {len(objects) + 1} /Root 1 0 R >>\nstartxref\n{xref_start}\n%%EOF\n".encode("ascii"))
    return bytes(out)


def minimal_png_bytes() -> bytes:
    def chunk(tag: bytes, data: bytes) -> bytes:
        return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)
    ihdr = struct.pack(">IIBBBBB", 2, 2, 8, 2, 0, 0, 0)
    raw = b"\x00\x10\x80\x80\x10\x80\x80\x00\x20\x90\x90\x20\x90\x90"
    idat = zlib.compress(raw)
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", ihdr) + chunk(b"IDAT", idat) + chunk(b"IEND", b"")


def login(port: int, email: str, password: str) -> tuple[str, int]:
    status, _, body = http_json(port, "POST", "/api/v1/auth/login", payload={"email": email, "password": password})
    assert status == 200, f"Login failed with HTTP {status}"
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

        # Verify V16 Flyway migration state and preserved baseline records
        v16_row = run_sql(
            mysql_port,
            "SELECT version, success, (SELECT COUNT(*) FROM flyway_schema_history WHERE success=0), "
            "(SELECT COUNT(*) FROM users), (SELECT COUNT(*) FROM organizations), "
            "(SELECT COUNT(*) FROM subscription_plans), (SELECT COUNT(*) FROM organization_verification_documents), "
            "(SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE()) "
            "FROM flyway_schema_history WHERE version='16';",
            database=SCHEMA,
        ).split("\t")
        assert v16_row[:7] == ["16", "1", "0", "7", "2", "4", "5"] and int(v16_row[7]) >= 65, f"Unexpected post-V16 baseline: {v16_row}"

        # Authenticate the 6 role accounts without logging secrets
        col_admin_tok, _ = login(app_port, "college.admin@exposync.example", creds["college.admin@exposync.example"])
        faculty_tok, _ = login(app_port, "faculty@exposync.example", creds["faculty@exposync.example"])
        ind_admin_tok, _ = login(app_port, "industry.admin@exposync.example", creds["industry.admin@exposync.example"])
        sup_tok, _ = login(app_port, "supervisor@exposync.example", creds["supervisor@exposync.example"])
        mentor_tok, mentor_id = login(app_port, "mentor@exposync.example", creds["mentor@exposync.example"])
        student_tok, student_id = login(app_port, "student@exposync.example", creds["student@exposync.example"])

        # Negative security & validation checks
        st, _, _ = http_json(app_port, "GET", "/api/v1/industry/projects")
        assert st == 401
        st, _, _ = http_json(app_port, "POST", "/api/v1/industry/projects", student_tok, {
            "title": "Illegal", "description": "Illegal create test.", "objectives": "Illegal objectives.",
            "startDate": "2026-12-20", "deadline": "2027-01-10"
        })
        assert st == 403
        st, _, _ = http_json(app_port, "POST", "/api/v1/industry/projects", mentor_tok, {
            "title": "Mentor Create", "description": "Mentor create test.", "objectives": "Mentor objectives.",
            "startDate": "2026-12-20", "deadline": "2027-01-10"
        })
        assert st == 403
        st, _, _ = http_json(app_port, "POST", "/api/v1/industry/projects", ind_admin_tok, {
            "title": "Bad Date Project", "description": "Invalid date order test.", "objectives": "Check deadline validation.",
            "startDate": "2027-01-20", "deadline": "2027-01-10"
        })
        assert st == 400

        # 1. Create Draft Project A -> Edit -> Add Milestones -> Assign Mentor -> Publish
        st, _, proj_a = http_json(app_port, "POST", "/api/v1/industry/projects", ind_admin_tok, {
            "title": "Smart Factory IIoT Gateway",
            "description": "Build a secure MQTT telemetry edge collector for factory sensors.",
            "exposureType": "LIVE_INDUSTRY_PROJECT",
            "mode": "INDIVIDUAL",
            "objectives": "Design resilient industrial MQTT ingestion and alerting.",
            "requirements": "Provide modular architecture doc and live telemetry demo.",
            "capacity": 1,
            "startDate": "2026-12-15",
            "deadline": "2027-01-31",
            "milestones": [
                {"title": "Architecture Blueprint", "description": "Design broker schema", "dueDate": "2026-12-30"},
                {"title": "Telemetry Implementation", "description": "Submit test report", "dueDate": "2027-01-25"},
            ],
        })
        assert st == 201 and proj_a["status"] == "DRAFT" and len(proj_a["milestones"]) == 2
        proj_a_id = proj_a["id"]
        m1_id = proj_a["milestones"][0]["id"]
        m2_id = proj_a["milestones"][1]["id"]

        # Verify DRAFT isolation before publish
        st, _, _ = http_json(app_port, "GET", f"/api/v1/student/projects/{proj_a_id}", student_tok)
        assert st == 404

        st, _, proj_a = http_json(app_port, "PUT", f"/api/v1/industry/projects/{proj_a_id}", ind_admin_tok, {
            "title": "Smart Factory IIoT Telemetry",
            "description": "Build a secure MQTT telemetry edge collector for factory sensors with alerts.",
            "exposureType": "LIVE_INDUSTRY_PROJECT",
            "mode": "INDIVIDUAL",
            "objectives": "Design resilient industrial MQTT ingestion, alerts and unit checks.",
            "requirements": "Submit PDF blueprint and PNG telemetry capture.",
            "submissionInstructions": "Attach PDF or PNG deliverable per milestone.",
            "capacity": 1,
            "startDate": "2026-12-15",
            "deadline": "2027-02-05",
        })
        assert st == 200 and proj_a["title"] == "Smart Factory IIoT Telemetry"

        st, _, proj_a = http_json(app_port, "POST", f"/api/v1/industry/projects/{proj_a_id}/mentor",
                                  sup_tok, {"mentorUserId": mentor_id})
        assert st == 200 and proj_a["mentorUserId"] == mentor_id

        st, _, proj_a = http_json(app_port, "POST", f"/api/v1/industry/projects/{proj_a_id}/publish", ind_admin_tok)
        assert st == 200 and proj_a["status"] == "ACTIVE"

        # Create unassigned Team Project B to verify mentor ownership isolation and cancel transition
        st, _, proj_b = http_json(app_port, "POST", "/api/v1/industry/projects", ind_admin_tok, {
            "title": "Unassigned Robotics Cohort",
            "description": "Collaborative kinematics calibration simulation.",
            "exposureType": "PRACTICAL_TRAINING",
            "mode": "TEAM",
            "teamName": "Robotics Cohort A",
            "objectives": "Validate multi-axis safety envelope limits.",
            "capacity": 3,
            "startDate": "2026-12-20",
            "deadline": "2027-02-15",
            "publish": True,
        })
        assert st == 201 and proj_b["status"] == "ACTIVE"
        proj_b_id = proj_b["id"]
        st, _, _ = http_json(app_port, "GET", f"/api/v1/industry/projects/{proj_b_id}", mentor_tok)
        assert st == 403

        # 2. Verify initial Student overview activeProjects == 0
        st, _, stu_ov_before = http_json(app_port, "GET", "/api/v1/student/overview", student_tok)
        assert st == 200 and stu_ov_before["activeProjects"] == 0

        # 3. Student discovers Project A and submits participation request; duplicate rejected
        st, _, discover = http_json(app_port, "GET", "/api/v1/student/projects/discover?search=IIoT", student_tok)
        assert st == 200 and any(p["id"] == proj_a_id for p in discover["items"])

        st, _, req = http_json(app_port, "POST", f"/api/v1/student/projects/{proj_a_id}/requests", student_tok, {
            "motivation": "Excited to design industrial MQTT pipelines and telemetry dashboards.",
        })
        assert st == 201 and req["status"] == "SUBMITTED"
        req_id = req["id"]

        st, _, _ = http_json(app_port, "POST", f"/api/v1/student/projects/{proj_a_id}/requests", student_tok, {
            "motivation": "Duplicate request should fail.",
        })
        assert st == 409

        # 4. CSE Faculty Coordinator inspects requests & approves (enrolling Student under capacity 1)
        st, _, req_list = http_json(app_port, "GET", "/api/v1/college/projects/requests", faculty_tok)
        assert st == 200 and any(r["id"] == req_id for r in req_list["items"])

        st, _, decided = http_json(app_port, "POST", f"/api/v1/college/projects/requests/{req_id}/decision",
                                   faculty_tok, {"decision": "APPROVE", "remarks": "Approved by CSE coordinator."})
        assert st == 200 and decided["status"] == "APPROVED", (st, decided)

        # Duplicate enrollment / full capacity rejected
        st, _, _ = http_json(app_port, "POST", f"/api/v1/college/projects/{proj_a_id}/nominations",
                             col_admin_tok, {"studentUserId": student_id, "remarks": "Duplicate check"})
        assert st == 409

        st, _, stu_ov_mid = http_json(app_port, "GET", "/api/v1/student/overview", student_tok)
        assert st == 200 and stu_ov_mid["activeProjects"] == 1

        # 5. College monitoring verifies Student project record visible to College Admin & CSE Faculty
        st, _, col_mon = http_json(app_port, "GET", "/api/v1/college/projects", faculty_tok)
        assert st == 200 and col_mon["total"] == 1 and col_mon["items"][0]["submissionStatus"] == "NOT_SUBMITTED"

        # 6. Student submits v1 PDF deliverable -> rejects unsupported .exe -> Mentor downloads PDF
        st, _ = http_multipart(
            app_port, f"/api/v1/student/projects/{proj_a_id}/submissions", student_tok,
            {"milestoneId": str(m1_id), "textContent": "Invalid binary test payload."},
            "attachment", "bad.exe", "application/octet-stream", b"MZ"
        )
        assert st == 400

        st, sub1 = http_multipart(
            app_port, f"/api/v1/student/projects/{proj_a_id}/submissions", student_tok,
            {
                "milestoneId": str(m1_id),
                "textContent": "Submitted architecture blueprint for MQTT broker and alert engine.",
                "repositoryUrl": "https://github.com/exposync/iiot-gateway",
            },
            "attachment", "blueprint.pdf", "application/pdf", minimal_pdf_bytes(),
        )
        assert st == 201 and sub1["revision"] == 1 and sub1["status"] == "SUBMITTED"
        sub1_id = sub1["id"]

        st, dl_headers, dl_bytes = http_raw(
            app_port, "GET", f"/api/v1/industry/projects/{proj_a_id}/submissions/{sub1_id}/attachment", mentor_tok
        )
        assert st == 200 and dl_headers.get("cache-control") == "no-store" and dl_bytes.startswith(b"%PDF-")

        # 7. Mentor requests revision -> Student resubmits v2 PNG -> Mentor approves Milestone 1 & Milestone 2
        st, _, rev1 = http_json(
            app_port, "POST", f"/api/v1/industry/projects/{proj_a_id}/submissions/{sub1_id}/review",
            mentor_tok, {"decision": "REQUEST_REVISION", "feedback": "Add PNG telemetry architecture diagram."},
        )
        assert st == 200 and rev1["status"] == "REVISION_REQUESTED"

        st, sub2 = http_multipart(
            app_port, f"/api/v1/student/projects/{proj_a_id}/submissions", student_tok,
            {"milestoneId": str(m1_id), "textContent": "Added telemetry architecture capture and updated broker specs."},
            "attachment", "diagram.png", "image/png", minimal_png_bytes(),
        )
        assert st == 201 and sub2["revision"] == 2 and sub2["status"] == "SUBMITTED"
        sub2_id = sub2["id"]

        st, _, app1 = http_json(
            app_port, "POST", f"/api/v1/industry/projects/{proj_a_id}/submissions/{sub2_id}/review",
            mentor_tok, {"decision": "APPROVE", "feedback": "Architecture blueprint and diagram approved."},
        )
        assert st == 200 and app1["status"] == "APPROVED"

        st, sub3 = http_multipart(
            app_port, f"/api/v1/student/projects/{proj_a_id}/submissions", student_tok,
            {
                "milestoneId": str(m2_id),
                "textContent": "Completed full end-to-end telemetry implementation and load verification.",
                "demonstrationUrl": "https://demo.exposync.example/telemetry",
            },
            None, None, None, None,
        )
        assert st == 201 and sub3["revision"] == 3
        st, _, _ = http_json(
            app_port, "POST", f"/api/v1/industry/projects/{proj_a_id}/submissions/{sub3['id']}/review",
            mentor_tok, {"decision": "APPROVE", "feedback": "Telemetry implementation verified."},
        )
        assert st == 200

        # 8. Industry Admin completes Project A -> activeProjects drops back to 0, progress 100%, college monitor COMPLETED
        st, _, completed = http_json(
            app_port, "POST", f"/api/v1/industry/projects/{proj_a_id}/complete",
            ind_admin_tok, {"reason": "All milestones approved."},
        )
        assert st == 200 and completed["status"] == "COMPLETED" and completed["progressPercent"] == 100

        st, _, stu_ov_after = http_json(app_port, "GET", "/api/v1/student/overview", student_tok)
        assert st == 200 and stu_ov_after["activeProjects"] == 0

        st, _, col_after = http_json(app_port, "GET", "/api/v1/college/projects", col_admin_tok)
        assert st == 200 and col_after["items"][0]["projectStatus"] == "COMPLETED" and col_after["items"][0]["submissionStatus"] == "APPROVED"

        # 9. Lifecycle closure transitions: Cancel Project B & Archive Project A
        st, _, cancelled = http_json(
            app_port, "POST", f"/api/v1/industry/projects/{proj_b_id}/cancel",
            ind_admin_tok, {"reason": "Deferred to next semester cohort."},
        )
        assert st == 200 and cancelled["status"] == "CANCELLED"

        st, _, archived = http_json(
            app_port, "POST", f"/api/v1/industry/projects/{proj_a_id}/close",
            ind_admin_tok, {"reason": "Archived post-completion."},
        )
        assert st == 200 and archived["status"] == "ARCHIVED"

        # 10. Notifications & Audit persistence check
        st, _, stu_notif = http_json(app_port, "GET", "/api/v1/notifications", student_tok)
        assert st == 200 and len(stu_notif["items"]) >= 2
        audit_cnt = int(run_sql(mysql_port, "SELECT COUNT(*) FROM project_audit_events;", database=SCHEMA))
        assert audit_cnt >= 9, f"Expected >= 9 project audit events, got {audit_cnt}"

        print(json.dumps({
            "mysqlVersion": version,
            "flywayVersion": v16_row[0],
            "tables": int(v16_row[7]),
            "preservedUsers": int(v16_row[3]),
            "preservedOrgs": int(v16_row[4]),
            "preservedPlans": int(v16_row[5]),
            "preservedDocs": int(v16_row[6]),
            "projectAuditEvents": audit_cnt,
            "lifecycleVerification": "PASSED",
        }))
    finally:
        stop_processes(app_proc, mysql_proc, mysql_port)
        shutil.rmtree(WORK, ignore_errors=True)


if __name__ == "__main__":
    main()
