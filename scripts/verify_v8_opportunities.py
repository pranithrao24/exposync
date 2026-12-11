"""Stage 2.1 acceptance against a new loopback MySQL instance and a copy of the packaged API."""
import base64
import concurrent.futures
import hashlib
import http.client
import json
import os
from pathlib import Path
import re
import secrets
import shutil
import socket
import struct
import subprocess
import threading
import time
import zlib

ROOT = Path(__file__).resolve().parents[1]
MYSQL = Path(os.environ.get("EXPOSYNC_TEST_MYSQL_BIN", r"C:\Program Files\MySQL\MySQL Server 8.0\bin"))
WORK = ROOT / ".cache" / ("opportunity-v8-test-" + secrets.token_hex(6))
PASSWORD = secrets.token_urlsafe(24)
COORDINATOR_PASSWORD = secrets.token_urlsafe(24)
INDUSTRY_STAFF_PASSWORD = secrets.token_urlsafe(24)
SCHEMA = "platform_admin_fixture"


def free_port():
    with socket.socket() as listener:
        listener.bind(("127.0.0.1", 0))
        return listener.getsockname()[1]


def sql(port, statement):
    command = [MYSQL / "mysql.exe", "--no-defaults", "--protocol=TCP", "-h127.0.0.1", f"-P{port}", "-uroot", "-N"]
    return subprocess.run(command, input=statement, text=True, capture_output=True, check=True, timeout=15).stdout.strip()


def wait_for(callback, service):
    for _ in range(120):
        if service.poll() is not None:
            raise RuntimeError(f"Fixture process exited. Inspect {WORK}")
        try:
            return callback()
        except (OSError, AssertionError, subprocess.CalledProcessError):
            time.sleep(0.3)
    raise RuntimeError(f"Fixture startup timed out. Inspect {WORK}")


def stop(service, mysql_port=None):
    if service is None:
        return
    try:
        if mysql_port is not None:
            subprocess.run([MYSQL / "mysqladmin.exe", "--no-defaults", "--protocol=TCP",
                            "-h127.0.0.1", f"-P{mysql_port}", "-uroot", "shutdown"],
                           check=False, capture_output=True, timeout=15)
    finally:
        if service.poll() is None:
            service.terminate()
            service.wait(timeout=15)


class SmtpSink:
    def __init__(self, port):
        self.messages = []
        self.stopping = threading.Event()
        self.listener = socket.socket()
        self.listener.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        self.listener.bind(("127.0.0.1", port))
        self.listener.listen()
        self.listener.settimeout(0.3)
        self.thread = threading.Thread(target=self._serve, daemon=True)

    def start(self):
        self.thread.start()

    def close(self):
        self.stopping.set()
        self.listener.close()
        self.thread.join(timeout=3)

    def _serve(self):
        while not self.stopping.is_set():
            try:
                connection, _ = self.listener.accept()
            except socket.timeout:
                continue
            except OSError:
                return
            with connection:
                self._handle(connection)

    def _handle(self, connection):
        connection.sendall(b"220 localhost ExpoSync test sink\r\n")
        stream = connection.makefile("rwb")
        message = bytearray()
        collecting = False
        while line := stream.readline():
            command = line.decode("utf-8", "replace").strip()
            upper = command.upper()
            if collecting:
                if line in (b".\r\n", b".\n"):
                    self.messages.append(message.decode("utf-8", "replace"))
                    message.clear()
                    collecting = False
                    stream.write(b"250 message accepted\r\n")
                    stream.flush()
                else:
                    message.extend(line)
            elif upper.startswith(("EHLO ", "HELO ")):
                stream.write(b"250-localhost\r\n250 SIZE 10485760\r\n")
                stream.flush()
            elif upper.startswith(("MAIL FROM:", "RCPT TO:")):
                stream.write(b"250 accepted\r\n")
                stream.flush()
            elif upper == "DATA":
                collecting = True
                stream.write(b"354 end with dot\r\n")
                stream.flush()
            elif upper == "QUIT":
                stream.write(b"221 closing connection\r\n")
                stream.flush()
                return
            else:
                stream.write(b"250 accepted\r\n")
                stream.flush()


def png():
    def chunk(kind, value):
        return struct.pack(">I", len(value)) + kind + value + struct.pack(">I", zlib.crc32(kind + value))
    header = struct.pack(">IIBBBBB", 1, 1, 8, 2, 0, 0, 0)
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", header) + chunk(b"IDAT", zlib.compress(b"\x00\x09\x95\x99")) + chunk(b"IEND", b"")


def multipart(registration=None, college=False, image=None, *, correction=None, uploads=None):
    boundary = secrets.token_hex(12)
    fields = ["institution", "representative"] + (["affiliation"] if college else [])
    parts = []
    details = ("correction", correction) if correction else ("registration", registration)
    if details[1]:
        parts.append(f'Content-Disposition: form-data; name="{details[0]}"\r\n'
                     'Content-Type: application/json\r\n\r\n'.encode() + json.dumps(details[1]).encode())
    if uploads is None:
        uploads = {name: ("fixture.png", "image/png", png() if image is None else image) for name in fields}
    for name, (filename, mime, content) in uploads.items():
        parts.append(f'Content-Disposition: form-data; name="{name}"; filename="{filename}"\r\n'
                     f'Content-Type: {mime}\r\n\r\n'.encode() + content)
    delimiter = ("--" + boundary).encode()
    body = b"".join(delimiter + b"\r\n" + part + b"\r\n" for part in parts) + delimiter + b"--\r\n"
    return body, "multipart/form-data; boundary=" + boundary


def pdf():
    content = b"%PDF-1.4\n"
    offsets = [0]
    for index, value in enumerate([
        b"<< /Type /Catalog /Pages 2 0 R >>",
        b"<< /Type /Pages /Count 1 /Kids [3 0 R] >>",
        b"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 200 200] >>",
    ], 1):
        offsets.append(len(content))
        content += f"{index} 0 obj\n".encode() + value + b"\nendobj\n"
    xref = len(content)
    content += b"xref\n0 4\n0000000000 65535 f \n"
    for offset in offsets[1:]:
        content += f"{offset:010} 00000 n \n".encode()
    return content + f"trailer\n<< /Size 4 /Root 1 0 R >>\nstartxref\n{xref}\n%%EOF\n".encode()


def api(port, path, expected, *, body=None, token=None, cookie=None, post=False, files=None,
        source="127.0.0.1", auth_header=True, method=None):
    connection = http.client.HTTPConnection("127.0.0.1", port, timeout=25, source_address=(source, 0))
    headers = {"X-ExpoSync-Auth": "1"} if auth_header else {}
    if token:
        headers["Authorization"] = "Bearer " + token
    if cookie:
        headers["Cookie"] = cookie
    payload = None
    if files:
        payload, headers["Content-Type"] = files
    elif body is not None:
        payload = json.dumps(body).encode()
        headers["Content-Type"] = "application/json"
    try:
        connection.request(method or ("POST" if payload is not None or post else "GET"),
                           "/api/v1" + path, payload, headers)
        response = connection.getresponse()
        raw = response.read()
        allowed = expected if isinstance(expected, tuple) else (expected,)
        assert response.status in allowed, (path, response.status, allowed, raw.decode(errors="replace"))
        data = json.loads(raw) if raw and "json" in (response.getheader("Content-Type") or "") else raw
        return response.status, data, response.headers
    finally:
        connection.close()


def main():
    WORK.mkdir(parents=True)
    java = Path(os.environ["JAVA_HOME"]) / "bin/java.exe"
    jar = WORK / "fixture.jar"
    shutil.copyfile(ROOT / "backend/target/exposync-0.1.0.jar", jar)
    db_port = free_port()
    app_port = free_port()
    while app_port == db_port:
        app_port = free_port()
    smtp_port = free_port()
    while smtp_port in (db_port, app_port):
        smtp_port = free_port()
    smtp = SmtpSink(smtp_port)
    smtp.start()
    mysql = [MYSQL / "mysqld.exe", "--no-defaults", f"--datadir={WORK / 'db'}", f"--log-error={WORK / 'mysql.log'}"]
    subprocess.run([*mysql, "--initialize-insecure"], check=True, capture_output=True, timeout=90)
    db = app = None
    completed = False
    try:
        db = subprocess.Popen([*mysql, f"--port={db_port}", "--bind-address=127.0.0.1", "--mysqlx=OFF"],
                              stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        wait_for(lambda: sql(db_port, "SELECT 1"), db)
        database_password = secrets.token_hex(24)
        migrator_password = secrets.token_hex(24)
        sql(db_port, f"CREATE DATABASE {SCHEMA}; CREATE USER 'fixture'@'127.0.0.1' IDENTIFIED BY '{database_password}';"
                     f"CREATE USER 'migrator'@'127.0.0.1' IDENTIFIED BY '{migrator_password}';"
                     f"GRANT SELECT, INSERT, UPDATE, DELETE ON {SCHEMA}.* TO 'fixture'@'127.0.0.1';"
                     f"GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX, REFERENCES "
                     f"ON {SCHEMA}.* TO 'migrator'@'127.0.0.1';")
        environment = {k: v for k, v in os.environ.items() if not k.startswith(("EXPOSYNC_", "SPRING_"))}
        environment.update(EXPOSYNC_DB_URL=f"jdbc:mysql://127.0.0.1:{db_port}/{SCHEMA}",
                           EXPOSYNC_DB_USERNAME="fixture", EXPOSYNC_DB_PASSWORD=database_password,
                           EXPOSYNC_FLYWAY_USERNAME="migrator", EXPOSYNC_FLYWAY_PASSWORD=migrator_password,
                           EXPOSYNC_JWT_SECRET=base64.b64encode(secrets.token_bytes(32)).decode(),
                           EXPOSYNC_EMAIL_MODE="development", EXPOSYNC_SMTP_HOST="127.0.0.1",
                           EXPOSYNC_SMTP_PORT=str(smtp_port), EXPOSYNC_SMTP_FROM="verification@exposync.test",
                           EXPOSYNC_EMAIL_VERIFY_URL="http://localhost:5173/verify-email")

        def start(target):
            with (WORK / f"api-v{target}.log").open("w") as log:
                return subprocess.Popen([java, "-jar", jar, "--spring.profiles.active=dev,mysql",
                                         f"--server.port={app_port}", f"--spring.flyway.target={target}"],
                                        env=environment, stdout=log, stderr=subprocess.STDOUT)

        def fixture_sql(statement):
            return sql(db_port, f"USE {SCHEMA}; " + statement)

        def request(path, expected, **options):
            return api(app_port, path, expected, **options)

        app = start(3)
        wait_for(lambda: request("/health/db", 200), app)
        fixture_sql("INSERT INTO organizations (id,kind,name,verified_at) VALUES "
                    "(1,'COLLEGE','Existing College',UTC_TIMESTAMP()),(2,'COLLEGE','Other College',UTC_TIMESTAMP()),"
                    "(3,'INDUSTRY','Existing Industry',UTC_TIMESTAMP()),(4,'INDUSTRY','Other Industry',UTC_TIMESTAMP());")
        legacy_rows = "SELECT id,kind,name,verified_at,verified_by FROM organizations ORDER BY id; SELECT * FROM roles ORDER BY id;"
        before_upgrade = fixture_sql(legacy_rows)
        stop(app)
        app = start(4)
        wait_for(lambda: request("/health/db", 200), app)
        assert fixture_sql("SELECT GROUP_CONCAT(version ORDER BY installed_rank) FROM flyway_schema_history WHERE success=1") == "1,2,3,4"
        assert fixture_sql(legacy_rows) == before_upgrade
        assert fixture_sql("SELECT COUNT(*) FROM organizations WHERE rejected_at IS NOT NULL OR suspended_at IS NOT NULL") == "0"
        assert fixture_sql("SELECT COUNT(*) FROM organization_verification_documents") == "0"
        assert fixture_sql("SELECT COUNT(*) FROM admin_audit_events") == "0"
        fixture_sql("INSERT INTO users (email_normalized,status,email_verified_at) "
                    "VALUES ('legacy@example.test','ACTIVE',UTC_TIMESTAMP(6)); "
                    "SET @actor=LAST_INSERT_ID(); "
                    "INSERT INTO organization_verification_documents "
                    "(organization_id,uploaded_by,category,content,accepted,reviewed_by,review_reason,reviewed_at) "
                    f"VALUES (1,@actor,'RECOGNITION',UNHEX('{png().hex()}'),1,@actor,'Legacy review',UTC_TIMESTAMP(6)); "
                    "INSERT INTO admin_audit_events (actor_id,action,target_type,target_id,outcome,reason) "
                    "VALUES (@actor,'DOCUMENT_REVIEWED','DOCUMENT',1,'ACCEPTED','Legacy review');")
        legacy_evidence = ("SELECT id, organization_id, uploaded_by, category, HEX(content), created_at, "
                           "accepted, reviewed_by, review_reason, reviewed_at FROM organization_verification_documents; "
                           "SELECT * FROM admin_audit_events;")
        evidence_before = fixture_sql(legacy_evidence)
        stop(app)
        backup = WORK / "pre-v5.sql"
        local_mysql = ["--no-defaults", "--protocol=TCP", "-h127.0.0.1", f"-P{db_port}", "-uroot"]
        subprocess.run([MYSQL / "mysqldump.exe", *local_mysql, "--single-transaction", "--quick",
                        "--no-tablespaces", "--set-gtid-purged=OFF", "--triggers",
                        f"--result-file={backup}", SCHEMA], check=True, timeout=30)
        restore_schema = SCHEMA + "_restore"
        sql(db_port, f"CREATE DATABASE {restore_schema}")
        with backup.open("rb") as dump:
            subprocess.run([MYSQL / "mysql.exe", *local_mysql, restore_schema], stdin=dump, check=True, timeout=30)
        assert sql(db_port, f"USE {restore_schema}; {legacy_evidence}") == evidence_before
        assert sql(db_port, f"USE {restore_schema}; SELECT MAX(version) FROM flyway_schema_history WHERE success=1") == "4"
        app = start(6)
        wait_for(lambda: request("/health/db", 200), app)
        assert fixture_sql("SELECT GROUP_CONCAT(version ORDER BY installed_rank) FROM flyway_schema_history WHERE success=1") == "1,2,3,4,5,6"
        assert fixture_sql(legacy_rows) == before_upgrade
        assert fixture_sql(legacy_evidence) == evidence_before
        assert fixture_sql("SELECT CONCAT(media_type,':',application_revision) FROM organization_verification_documents") == "image/png:1"
        fixture_sql("""
            INSERT INTO user_roles (user_id, role_id)
            SELECT u.id, r.id FROM users u JOIN roles r ON r.code = 'INDUSTRY_SUPERVISOR'
            WHERE u.email_normalized = 'legacy@example.test';
            INSERT INTO account_registrations
                (user_id, organization_id, display_name, verified_at)
            SELECT id, 3, 'Legacy Industry Supervisor', UTC_TIMESTAMP(6)
            FROM users WHERE email_normalized = 'legacy@example.test';
        """)
        v6_integrity = (
            "SELECT COUNT(*) FROM users; "
            "SELECT COUNT(*) FROM organizations; "
            "SELECT COUNT(*) FROM account_registrations; "
            "SELECT COUNT(*) FROM user_roles; "
            "SELECT GROUP_CONCAT(CONCAT(r.code,':',counts.role_count) ORDER BY r.code) "
            "FROM roles r LEFT JOIN (SELECT role_id, COUNT(*) AS role_count FROM user_roles GROUP BY role_id) counts "
            "ON counts.role_id=r.id; "
            "SELECT COUNT(*) FROM account_registrations WHERE organization_id IN (3,4);"
        )
        v6_before = fixture_sql(v6_integrity)
        stop(app)
        v7_backup = WORK / "pre-v7.sql"
        subprocess.run([MYSQL / "mysqldump.exe", *local_mysql, "--single-transaction", "--quick",
                        "--no-tablespaces", "--set-gtid-purged=OFF", "--triggers",
                        f"--result-file={v7_backup}", SCHEMA], check=True, timeout=30)
        if not v7_backup.is_file() or v7_backup.stat().st_size == 0:
            raise RuntimeError("The V6 fixture backup is empty.")
        v7_restore = SCHEMA + "_v7_restore"
        sql(db_port, f"CREATE DATABASE {v7_restore}")
        with v7_backup.open("rb") as dump:
            subprocess.run([MYSQL / "mysql.exe", *local_mysql, v7_restore], stdin=dump, check=True, timeout=30)
        assert sql(db_port, f"USE {v7_restore}; {v6_integrity}") == v6_before
        assert sql(db_port, f"USE {v7_restore}; SELECT MAX(version) FROM flyway_schema_history WHERE success=1") == "6"
        app = start(7)
        wait_for(lambda: request("/health/db", 200), app)
        assert fixture_sql("SELECT GROUP_CONCAT(version ORDER BY installed_rank) FROM flyway_schema_history WHERE success=1") == "1,2,3,4,5,6,7"
        assert fixture_sql(legacy_rows) == before_upgrade
        assert fixture_sql(legacy_evidence) == evidence_before
        assert fixture_sql("SELECT COUNT(*) FROM industry_profiles") == "2"
        assert fixture_sql("SELECT CONCAT(industry_id,':',role_code,':',is_active) FROM industry_staff") == "3:INDUSTRY_SUPERVISOR:1"

        def login(name, expected=200, source=None):
            source = source or {
                "industry": "127.0.0.4", "industry-other": "127.0.0.5",
                "legacy": "127.0.0.6", "industry-staff": "127.0.0.7",
                "browser-staff": "127.0.0.8",
            }.get(name, "127.0.0.1")
            _, result, headers = request("/auth/login", expected, source=source, body={
                "email": name + "@example.test",
                "password": COORDINATOR_PASSWORD if name == "faculty"
                else INDUSTRY_STAFF_PASSWORD if name in ("industry-staff", "browser-staff")
                else PASSWORD})
            return result.get("accessToken"), (headers.get("Set-Cookie") or "").split(";")[0]

        def invitation_token_for(email, route):
            for _ in range(100):
                for message in reversed(smtp.messages):
                    match = re.search(r"#token=([A-Za-z0-9_-]{43})", message)
                    if match and route in message and email.lower() in message.lower():
                        return match.group(1)
                time.sleep(0.1)
            raise AssertionError(f"The loopback SMTP sink did not receive the {route} for {email}.")

        registration = {"email": "student@example.test", "password": PASSWORD, "displayName": "Fixture Student", "collegeId": 1}
        request("/auth/register/student", 202, body=registration)
        student_id = int(fixture_sql("SELECT id FROM users WHERE email_normalized='student@example.test'"))
        for username, role, organization in [("admin", "PLATFORM_ADMIN", None), ("second", "PLATFORM_ADMIN", None),
                                             ("college", "COLLEGE_ADMIN", 1), ("other", "COLLEGE_ADMIN", 2),
                                             ("industry", "INDUSTRY_ADMIN", 3),
                                             ("industry-other", "INDUSTRY_ADMIN", 4)]:
            subject = "'fixture-google-link'" if username == "admin" else "NULL"
            fixture_sql("INSERT INTO users (email_normalized,password_hash,status,email_verified_at,google_subject) "
                        f"SELECT '{username}@example.test',password_hash,'ACTIVE',UTC_TIMESTAMP(),{subject} FROM users WHERE id={student_id};")
            account = fixture_sql(f"SELECT id FROM users WHERE email_normalized='{username}@example.test'")
            fixture_sql(f"INSERT INTO user_roles SELECT {account},id,UTC_TIMESTAMP() FROM roles WHERE code='{role}';")
            if organization:
                fixture_sql("INSERT INTO account_registrations (user_id,organization_id,display_name,verified_at) "
                            f"VALUES ({account},{organization},'{username}',UTC_TIMESTAMP());")
        fixture_sql("UPDATE users legacy JOIN users student "
                    "ON student.email_normalized='student@example.test' "
                    "SET legacy.password_hash=student.password_hash "
                    "WHERE legacy.email_normalized='legacy@example.test';")

        admin, _ = login("admin")
        college, college_cookie = login("college")
        other, _ = login("other")
        industry, _ = login("industry")
        industry_other, _ = login("industry-other")
        legacy_industry_staff, _ = login("legacy")
        request("/admin/overview", 401)
        request("/admin/overview", 403, token=college)
        request("/admin/audit", 403, token=other)
        request("/admin/organizations?size=101", 400, token=admin)
        _, summary, _ = request("/admin/overview", 200, token=admin)
        assert summary["statistics"]["colleges"] == 2 and summary["statistics"]["students"] == 1
        assert summary["recentActivity"][0]["reason"] == "Legacy review"

        token = secrets.token_urlsafe(32)
        digest = hashlib.sha256(token.encode()).hexdigest()
        fixture_sql("INSERT INTO email_verification_tokens (digest,user_id,email_normalized,expires_at) "
                    f"VALUES ('{digest}',{student_id},'student@example.test',UTC_TIMESTAMP()+INTERVAL 5 MINUTE);")
        request("/auth/email/verify", 204, body={"token": token})
        request("/auth/email/verify", 400, body={"token": token})
        assert not request("/verification/students", 200, token=other)[1]
        request(f"/verification/students/{student_id}/approve", 404, token=other, body={"identityAndEmailVerified": True})
        request(f"/verification/students/{student_id}/approve", 204, token=college, body={"identityAndEmailVerified": True})
        student, _ = login("student")

        print("V7 fixtures authenticated successfully.", flush=True)

        before = fixture_sql(
            "SELECT COUNT(*) FROM users;"
            "SELECT COUNT(*) FROM organizations;"
            "SELECT COUNT(*) FROM account_registrations;"
            "SELECT COUNT(*) FROM user_roles;"
        )

        stop(app)
        app = None

        backup = WORK / "pre-v8.sql"

        subprocess.run([
            MYSQL / "mysqldump.exe",
            *local_mysql,
            "--single-transaction",
            "--quick",
            "--no-tablespaces",
            "--set-gtid-purged=OFF",
            "--triggers",
            f"--result-file={backup}",
            SCHEMA
        ], check=True, timeout=30)

        assert backup.stat().st_size > 0

        restore = SCHEMA + "_v8_restore"
        sql(db_port, f"CREATE DATABASE {restore}")

        with backup.open("rb") as dump:
            subprocess.run([
                MYSQL / "mysql.exe",
                *local_mysql,
                restore
            ], stdin=dump, check=True, timeout=30)

        assert sql(db_port,
            f"USE {restore}; "
            "SELECT COUNT(*) FROM users;"
            "SELECT COUNT(*) FROM organizations;"
            "SELECT COUNT(*) FROM account_registrations;"
            "SELECT COUNT(*) FROM user_roles;"
        ) == before

        print("Disposable V7 backup and restore passed.", flush=True)

        app = start(8)
        wait_for(lambda: request("/health/db", 200), app)

        assert fixture_sql(
            "SELECT GROUP_CONCAT(version ORDER BY installed_rank) "
            "FROM flyway_schema_history WHERE success=1"
        ) == "1,2,3,4,5,6,7,8"

        assert fixture_sql(
            "SELECT COUNT(*) FROM users;"
            "SELECT COUNT(*) FROM organizations;"
            "SELECT COUNT(*) FROM account_registrations;"
            "SELECT COUNT(*) FROM user_roles;"
        ) == before

        assert fixture_sql(
            "SELECT COUNT(*) FROM industry_opportunities"
        ) == "0"

        assert fixture_sql(
            "SELECT COUNT(*) FROM exposure_sessions"
        ) == "0"

        print("V8 migration and record-count checks passed.", flush=True)

        industry, _ = login("industry")
        industry_other, _ = login("industry-other")
        college, _ = login("college")
        student, _ = login("student")

        request("/student/overview", 200, token=student)
        request("/student/profile", 200, token=student)

        print("Isolated Student API checks passed.", flush=True)

        request("/industry/opportunities", 401)
        request("/industry/opportunities", 403, token=student)
        request("/industry/opportunities", 200, token=industry)
        request("/student/opportunities", 200, token=student)
        request("/college/opportunities", 200, token=college)

        print("Opportunity listing and authorization checks passed.", flush=True)


        from datetime import datetime, timedelta, timezone

        opportunity = {
            "title": "Fixture Industrial Visit",
            "exposureType": "INDUSTRIAL_VISIT",
            "description": "A supervised industrial exposure program for students.",
            "deliveryMode": "ON_SITE",
            "location": "Fixture Manufacturing Plant",
            "pricingType": "FREE",
            "basePrice": 0,
            "currency": "INR",
            "eligibilityCriteria": "Engineering students",
            "safetyNotes": "Protective equipment required.",
            "status": "DRAFT"
        }

        base = "/industry/opportunities"

        created = request(
            base, 201, token=industry, body=opportunity
        )[1]

        oid = created["id"]
        detail = f"{base}/{oid}"

        assert created["status"] == "DRAFT"

        request(detail, 200, token=industry)
        request(detail, 404, token=industry_other)
        request(f"/student/opportunities/{oid}", 404, token=student)
        request(f"/college/opportunities/{oid}", 404, token=college)

        opportunity["title"] = "Updated Fixture Industrial Visit"

        updated = request(
            detail, 200, token=industry,
            body=opportunity, method="PUT"
        )[1]

        assert updated["title"] == opportunity["title"]

        request(
            detail, 404, token=industry_other,
            body=opportunity, method="PUT"
        )

        request(
            base, 400, token=industry,
            body={**opportunity, "title": "X"}
        )

        request(
            base, 400, token=industry,
            body={**opportunity, "location": ""}
        )

        request(
            base, 400, token=industry,
            body={**opportunity, "pricingType": "PAID", "basePrice": 0}
        )

        print("Opportunity CRUD checks passed.", flush=True)

        start_at = datetime.now(timezone.utc) + timedelta(days=7)
        end_at = start_at + timedelta(hours=3)

        session = {
            "title": "Morning Industrial Visit",
            "startAt": start_at.isoformat(),
            "endAt": end_at.isoformat(),
            "capacity": 30,
            "pricingType": "FREE",
            "price": 0,
            "currency": "INR",
            "state": "SCHEDULED"
        }

        sessions = detail + "/sessions"

        created_session = request(
            sessions, 201, token=industry, body=session
        )[1]

        sid = created_session["id"]
        session_detail = f"{sessions}/{sid}"

        assert created_session["capacity"] == 30
        assert created_session["bookedCount"] == 0

        session["capacity"] = 40

        updated_session = request(
            session_detail, 200, token=industry,
            body=session, method="PUT"
        )[1]

        assert updated_session["capacity"] == 40

        request(
            session_detail + "/status", 200,
            token=industry, body={"state": "OPEN"},
            method="PATCH"
        )

        assert any(
            item["id"] == sid
            for item in request(sessions, 200, token=industry)[1]
        )

        assert any(
            item["id"] == sid
            for item in request("/industry/sessions", 200, token=industry)[1]
        )

        request(
            sessions, 400, token=industry,
            body={**session, "capacity": 0}
        )

        request(
            sessions, 400, token=industry,
            body={**session, "capacity": 5001}
        )

        request(
            sessions, 400, token=industry,
            body={**session, "endAt": session["startAt"]}
        )

        request(
            sessions, 400, token=industry,
            body={**session, "pricingType": "PAID", "price": -100}
        )

        request(sessions, 404, token=industry_other)

        request(
            session_detail, 404, token=industry_other,
            body=session, method="PUT"
        )

        print("Session CRUD and validation checks passed.", flush=True)

        published = request(
            detail + "/status", 200,
            token=industry, body={"status": "PUBLISHED"},
            method="PATCH"
        )[1]

        assert published["status"] == "PUBLISHED"

        for role, token in [("student", student), ("college", college)]:
            listing = request(
                f"/{role}/opportunities", 200, token=token
            )[1]

            assert any(item["id"] == oid for item in listing["items"])

            result = request(
                f"/{role}/opportunities/{oid}", 200, token=token
            )[1]

            assert result["opportunity"]["id"] == oid
            assert any(item["id"] == sid for item in result["sessions"])

        print("Student and College discovery checks passed.", flush=True)

        request(
            detail + "/status", 404,
            token=industry_other,
            body={"status": "ARCHIVED"}, method="PATCH"
        )

        request(
            detail + "/status", 200,
            token=industry,
            body={"status": "ARCHIVED"}, method="PATCH"
        )

        request(f"/student/opportunities/{oid}", 404, token=student)
        request(f"/college/opportunities/{oid}", 404, token=college)

        request(sessions, 409, token=industry, body=session)

        print("Cross-industry isolation and archival checks passed.", flush=True)

        completed = True
    finally:
        stop(app)
        stop(db, db_port)
        smtp.close()
        if completed:
            for attempt in range(10):
                try:
                    shutil.rmtree(WORK)
                    break
                except PermissionError:
                    if attempt == 9:
                        raise
                    time.sleep(1)


if __name__ == "__main__":
    main()
