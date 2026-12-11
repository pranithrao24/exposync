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
WORK = ROOT / ".cache" / ("platform-admin-test-" + secrets.token_hex(6))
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
        request("/admin/users", 403, token=student)
        _, listing, _ = request("/admin/users?role=STUDENT&status=ACTIVE&search=fixture", 200, token=admin)
        assert listing["total"] == 1 and listing["items"][0]["id"] == student_id
        assert not {"passwordHash", "googleSubject", "refreshToken"} & listing["items"][0].keys()

        def register_student(name, title, college_id):
            request("/auth/register/student", 202, body={
                "email": name + "@example.test", "password": PASSWORD,
                "displayName": title, "collegeId": college_id,
            })
            user_id = int(fixture_sql(
                f"SELECT id FROM users WHERE email_normalized='{name}@example.test'"))
            fixture_sql(f"UPDATE users SET email_verified_at=UTC_TIMESTAMP(6) WHERE id={user_id}")
            return user_id

        assert request("/college/overview", 401)[0] == 401
        request("/college/overview", 403, token=admin)
        profile = request("/college/profile", 200, token=college)[1]
        assert profile["collegeName"] == "Existing College" and profile["verificationStatus"] == "VERIFIED"
        request("/college/profile", 200, token=college, body={
            "address": "Fixture campus address", "contactEmail": "contact@example.test",
            "contactPhone": "+1 555 0100", "website": "https://college.example.test",
        }, method="PUT")
        profile = request("/college/profile", 200, token=college)[1]
        assert profile["collegeName"] == "Existing College" and profile["address"] == "Fixture campus address"
        assert fixture_sql("SELECT name FROM organizations WHERE id=1") == "Existing College"

        department = request("/college/departments", 201, token=college, body={"name": "Electrical Engineering"})[1]
        department_id = department["id"]
        second_department = request("/college/departments", 201, token=college,
                                    body={"name": "Computer Science"})[1]["id"]
        request("/college/departments", 409, token=college, body={"name": " electrical engineering "})
        department = request(f"/college/departments/{department_id}", 200, token=college,
                             body={"name": "Electrical and Computer Engineering"}, method="PUT")[1]
        assert department["name"] == "Electrical and Computer Engineering"
        request(f"/college/departments/{second_department}/status", 200, token=college,
                body={"active": False}, method="PATCH")
        request(f"/college/departments/{second_department}/status", 200, token=college,
                body={"active": True}, method="PATCH")

        pending_student_id = register_student("dashboard-student", "Dashboard Pending Student", 1)
        rejected_student_id = register_student("reject-student", "Dashboard Rejected Student", 1)
        cross_college_student_id = register_student("cross-college-student", "Other College Student", 2)
        request(f"/college/students/{student_id}", 200, token=college)
        request(f"/college/students/{cross_college_student_id}", 404, token=college)
        _, foreign_directory, _ = request("/college/students?search=Other%20College", 200, token=college)
        assert foreign_directory["total"] == 0
        request(f"/college/students/{student_id}", 404, token=other)
        request(f"/college/students/{student_id}", 403, token=student)
        request(f"/college/students/{student_id}", 403, token=admin)
        request(f"/college/students/{student_id}", 200, token=college, body={
            "rollNumber": "FIX-001", "departmentId": department_id,
        }, method="PATCH")
        request(f"/college/students/{pending_student_id}", 200, token=college, body={
            "rollNumber": "FIX-002", "departmentId": department_id,
        }, method="PATCH")
        request(f"/college/students/{rejected_student_id}", 200, token=college, body={
            "rollNumber": "FIX-003", "departmentId": second_department,
        }, method="PATCH")
        request(f"/college/students/{pending_student_id}", 409, token=college, body={
            "rollNumber": "FIX-001", "departmentId": department_id,
        }, method="PATCH")
        _, by_roll_number, _ = request("/college/students?search=FIX-002&verificationStatus=PENDING", 200, token=college)
        assert by_roll_number["total"] == 1 and by_roll_number["items"][0]["id"] == pending_student_id
        request(f"/verification/students/{rejected_student_id}/reject", 204, token=college,
                body={"reason": "Fixture affiliation could not be confirmed."})
        rejected_detail = request(f"/college/students/{rejected_student_id}", 200, token=college)[1]
        assert rejected_detail["student"]["verificationStatus"] == "REJECTED"
        assert rejected_detail["history"][0]["reason"] == "Fixture affiliation could not be confirmed."
        assert fixture_sql(f"SELECT status FROM users WHERE id={rejected_student_id}") == "PENDING_VERIFICATION"
        queue = request("/verification/students", 200, token=college)[1]
        assert [row["id"] for row in queue] == [pending_student_id]
        overview = request("/college/overview", 200, token=college)[1]
        assert overview["totalDepartments"] == 2 and overview["totalStudents"] == 3
        assert overview["verifiedStudents"] == 1 and overview["pendingStudentRequests"] == 1
        assert overview["recentActivity"]

        request("/industry/overview", 401)
        request("/industry/overview", 403, token=college)
        industry_overview = request("/industry/overview", 200, token=industry)[1]
        assert industry_overview["industryName"] == "Existing Industry"
        assert industry_overview["activeSupervisors"] == 1 and industry_overview["activeMentors"] == 0
        assert industry_overview["canManageStaff"] and industry_overview["recentActivity"] == []
        industry_profile = request("/industry/profile", 200, token=industry)[1]
        assert industry_profile["industryName"] == "Existing Industry"
        assert industry_profile["verificationStatus"] == "VERIFIED"
        request("/industry/profile", 200, token=industry, method="PUT", body={
            "industryType": "Manufacturing", "description": "Fixture industry description",
            "address": "Fixture industrial address", "contactEmail": "contact@industry.example.test",
            "contactPhone": "+1 555 0200", "website": "https://industry.example.test",
        })
        industry_profile = request("/industry/profile", 200, token=industry)[1]
        assert industry_profile["industryType"] == "Manufacturing"
        assert industry_profile["verificationStatus"] == "VERIFIED"
        assert fixture_sql("SELECT name FROM organizations WHERE id=3") == "Existing Industry"
        request("/industry/profile", 400, token=industry, method="PUT", body={"website": "javascript:alert(1)"})
        request("/industry/profile", 403, token=legacy_industry_staff, method="PUT", body={"address": "Not permitted"})
        request("/industry/staff", 403, token=legacy_industry_staff)
        request("/industry/profile", 403, token=college, method="PUT", body={"address": "Cross-tenant"})
        request("/industry/staff", 409, token=industry, body={
            "displayName": "Other College Account", "email": "other@example.test", "role": "INDUSTRY_MENTOR",
        })
        request("/industry/staff", 400, token=industry, body={
            "displayName": "Invalid Role", "email": "invalid-role@example.test", "role": "PLATFORM_ADMIN",
        })
        request("/industry/overview", 200, token=industry_other)
        _, foreign_staff, _ = request("/industry/staff?search=Legacy", 200, token=industry_other)
        assert not foreign_staff
        legacy_staff_id = int(fixture_sql("SELECT id FROM users WHERE email_normalized='legacy@example.test'"))
        request(f"/industry/staff/{legacy_staff_id}/status", 404, token=industry_other,
                body={"role": "INDUSTRY_SUPERVISOR", "active": False}, method="PATCH")

        request("/industry/staff", 202, token=industry, body={
            "displayName": "Synthetic Supervisor", "email": "industry-staff@example.test",
            "role": "INDUSTRY_SUPERVISOR",
        })
        supervisor_invitation = invitation_token_for("industry-staff@example.test", "industry-invite")
        request("/industry/staff", 409, token=industry, body={
            "displayName": "Duplicate Supervisor", "email": "industry-staff@example.test",
            "role": "INDUSTRY_SUPERVISOR",
        })
        request("/auth/industry-invitations/accept", 204,
                body={"token": supervisor_invitation, "password": INDUSTRY_STAFF_PASSWORD})
        request("/auth/industry-invitations/accept", 400,
                body={"token": supervisor_invitation, "password": INDUSTRY_STAFF_PASSWORD})
        industry_staff_token, _ = login("industry-staff")
        request("/industry/overview", 200, token=industry_staff_token)
        request("/industry/staff", 403, token=industry_staff_token)
        request("/industry/profile", 403, token=industry_staff_token, method="PUT", body={"address": "Denied"})
        industry_members = request("/industry/staff?role=INDUSTRY_SUPERVISOR&status=ACTIVE", 200, token=industry)[1]
        assert {item["email"] for item in industry_members} >= {
            "legacy@example.test", "industry-staff@example.test",
        }

        request("/industry/staff", 202, token=industry, body={
            "displayName": "Existing Industry Supervisor", "email": "legacy@example.test",
            "role": "INDUSTRY_MENTOR",
        })
        existing_invitation = invitation_token_for("legacy@example.test", "industry-invite")
        request("/auth/industry-invitations/accept", 409, body={"token": existing_invitation})
        legacy_industry_staff, _ = login("legacy")
        request("/auth/industry-invitations/accept", 204, token=legacy_industry_staff,
                body={"token": existing_invitation})
        roles_after_existing_invite = request("/auth/me", 200, token=legacy_industry_staff)[1]["roles"]
        assert {"INDUSTRY_SUPERVISOR", "INDUSTRY_MENTOR"} <= set(roles_after_existing_invite)
        industry_overview = request("/industry/overview", 200, token=industry)[1]
        assert industry_overview["activeSupervisors"] == 2 and industry_overview["activeMentors"] == 1
        assert industry_overview["recentActivity"]

        request(f"/industry/staff/{legacy_staff_id}/status", 204, token=industry, method="PATCH",
                body={"role": "INDUSTRY_SUPERVISOR", "active": False})
        request("/industry/overview", 401, token=legacy_industry_staff)
        request(f"/industry/staff/{legacy_staff_id}/status", 204, token=industry, method="PATCH",
                body={"role": "INDUSTRY_SUPERVISOR", "active": True})
        legacy_industry_staff, _ = login("legacy")
        request("/industry/overview", 200, token=legacy_industry_staff)

        browser_industry_invitee = "browser-staff@example.test"
        request("/industry/staff", 202, token=industry, body={
            "displayName": "Browser Industry Staff", "email": browser_industry_invitee,
            "role": "INDUSTRY_MENTOR",
        })
        browser_industry_invitation = invitation_token_for(browser_industry_invitee, "industry-invite")
        request("/industry/invitations/99999/revoke", 404, token=industry, method="POST")
        audit_actions = fixture_sql(
            "SELECT GROUP_CONCAT(DISTINCT action ORDER BY action) FROM industry_audit_events WHERE industry_id=3")
        for action in ("INDUSTRY_PROFILE_UPDATED", "INDUSTRY_STAFF_INVITED", "INDUSTRY_STAFF_ONBOARDED",
                       "INDUSTRY_STAFF_DEACTIVATED", "INDUSTRY_STAFF_ACTIVATED"):
            assert action in audit_actions

        invite_status, _, _ = request("/college/coordinators", 202, token=college, body={
            "displayName": "Fixture Coordinator", "email": "faculty@example.test",
            "departmentId": department_id,
        }, post=True)
        assert invite_status == 202
        invitation_token = None
        for _ in range(100):
            for message in reversed(smtp.messages):
                match = re.search(r"#token=([A-Za-z0-9_-]{43})", message)
                if match and "faculty-invite" in message:
                    invitation_token = match.group(1)
                    break
            if invitation_token:
                break
            time.sleep(0.1)
        assert invitation_token, "The loopback SMTP sink did not receive the faculty invitation."

        def register_org(name, title, kind="industry", image=None, verify=False, source="127.0.0.2"):
            body = {"email": name + "@example.test", "password": PASSWORD, "displayName": title + " Representative",
                    "organizationName": title + (" College" if kind == "college" else " Industry")}
            request("/auth/register/" + kind, 400 if image else 202,
                    files=multipart(body, college=kind == "college", image=image), source=source)
            row = fixture_sql(f"SELECT id FROM users WHERE email_normalized='{name}@example.test'")
            if image:
                assert row == ""
                return None
            if verify:
                fixture_sql(f"UPDATE users SET email_verified_at=UTC_TIMESTAMP() WHERE id={int(row)}")
            return int(fixture_sql(f"SELECT organization_id FROM account_registrations WHERE user_id={int(row)}"))

        register_org("invalid", "Invalid", image=b"<html>not an image</html>")
        pending = register_org("pending", "Review")
        rejected = register_org("rejected", "Reject", verify=True)
        register_org("browser", "Browser", kind="college", verify=True)
        _, page, _ = request("/admin/organizations?kind=INDUSTRY&status=PENDING&size=1&page=1", 200, token=admin)
        assert page["total"] == 2 and len(page["items"]) == 1
        _, results, _ = request("/admin/organizations?search=review", 200, token=admin)
        assert results["items"][0]["id"] == pending
        path = f"/admin/organizations/{pending}"
        documents = request(path, 200, token=admin)[1]["documents"]
        assert len(documents) == 2 and all(doc["accepted"] is None for doc in documents)
        document = documents[0]["id"]
        request(f"{path}/documents/{document}", 401)
        request(f"{path}/documents/{document}", 403, token=college)
        request(f"/admin/organizations/{rejected}/documents/{document}", 404, token=admin)
        _, content, headers = request(f"{path}/documents/{document}", 200, token=admin)
        assert content.startswith(b"\x89PNG") and "attachment" in headers["Content-Disposition"]
        approve = dict(action="APPROVE", reason="Fixture approval.")
        request(path + "/decision", 409, token=admin, body=approve)
        for doc in documents:
            request(f"{path}/documents/{doc['id']}/review", 204, token=admin,
                    body={"accepted": True, "reason": "Fixture evidence checked."})
        request(path + "/decision", 409, token=admin, body=approve)
        assert request(path, 200, token=admin)[1]["organization"]["status"] == "PENDING"
        assert fixture_sql(f"SELECT COUNT(*) FROM admin_audit_events WHERE action='ORGANIZATION_APPROVE' AND target_id={pending}") == "0"
        fixture_sql("UPDATE users SET email_verified_at=UTC_TIMESTAMP() WHERE email_normalized='pending@example.test'")
        with concurrent.futures.ThreadPoolExecutor(max_workers=2) as executor:
            statuses = list(executor.map(lambda _: request(path + "/decision", (204, 409), token=admin, body=approve)[0], range(2)))
        assert sorted(statuses) == [204, 409]
        request(f"/admin/organizations/{rejected}/decision", 400, token=admin, body=dict(action="REJECT", reason=" "))
        rejected_path = f"/admin/organizations/{rejected}"
        rejected_documents = request(rejected_path, 200, token=admin)[1]["documents"]
        old_document = rejected_documents[0]["id"]
        request(f"{rejected_path}/documents/{old_document}/review", 204, token=admin,
                body={"accepted": False, "reason": "Replace outdated business registration."})
        request(f"/admin/organizations/{rejected}/decision", 204, token=admin, body=dict(action="REJECT", reason="Fixture rejection."))
        login("rejected", 401)
        login("pending")
        application_path = "/auth/application"
        request(application_path, 401)
        for username in ("student", "pending"):
            request(application_path + "/login", 401, source="127.0.0.3",
                    body={"email": username + "@example.test", "password": PASSWORD})
        _, _, admission = request(application_path + "/login", 204, source="127.0.0.3",
                                  body={"email": "rejected@example.test", "password": PASSWORD})
        cookie = admission["Set-Cookie"].split(";")[0]
        assert cookie.startswith("JSESSIONID=") and "HttpOnly" in admission["Set-Cookie"]
        request(application_path, 403, cookie=cookie, auth_header=False)
        request("/admin/overview", 401, cookie=cookie)
        request("/portals/industry", 401, cookie=cookie)
        request("/auth/refresh", 401, cookie=cookie, post=True)
        application = request(application_path, 200, cookie=cookie)[1]
        assert application["application"]["organizationId"] == rejected
        assert application["rejectionReasons"] == ["Fixture rejection."]
        correction = dict(applicationRevision=1, organizationName="Corrected Industry",
                          displayName="Corrected Representative", organizationId=pending, status="VERIFIED")
        request(application_path + "/submit", 400, cookie=cookie, files=multipart(correction=correction, uploads={}))
        replacement = multipart(correction=correction, uploads={"institution": ("evidence.pdf", "application/pdf", pdf())})
        request(application_path + "/submit", 403, cookie=cookie, files=replacement, auth_header=False)
        with concurrent.futures.ThreadPoolExecutor(max_workers=3) as executor:
            submissions = [executor.submit(request, application_path + "/submit", (204, 409), cookie=cookie,
                                           files=replacement) for _ in range(2)]
            stale_review = executor.submit(request, f"{rejected_path}/documents/{old_document}/review", (404, 409),
                                           token=admin, body={"accepted": True, "reason": "Stale review."})
            assert sorted(submission.result()[0] for submission in submissions) == [204, 409]
            stale_review.result()
        details = request(rejected_path, 200, token=admin)[1]
        assert details["organization"]["status"] == "PENDING" and details["organization"]["name"] == "Corrected Industry"
        assert details["organization"]["applicationRevision"] == 2
        assert request(path, 200, token=admin)[1]["organization"]["name"] == "Review Industry"
        assert len(details["documents"]) == 2 and all(doc["accepted"] is None for doc in details["documents"])
        assert len(details["previousDocuments"]) == 2 and details["previousDocuments"][0]["accepted"] is False
        assert details["previousDocuments"][0]["reviewReason"] == "Replace outdated business registration."
        pdf_document = next(doc["id"] for doc in details["documents"] if doc["mediaType"] == "application/pdf")
        request(f"{rejected_path}/documents/{pdf_document}", 401, cookie=cookie)
        _, content, download_headers = request(f"{rejected_path}/documents/{pdf_document}", 200, token=admin)
        assert content.startswith(b"%PDF-") and download_headers["Content-Type"] == "application/pdf"
        assert download_headers["X-Content-Type-Options"] == "nosniff" and ".pdf" in download_headers["Content-Disposition"]
        request(rejected_path + "/decision", 409, token=admin, body=dict(action="REJECT", reason="Stale.", applicationRevision=1))
        request(rejected_path + "/decision", 409, token=admin, body=dict(approve, applicationRevision=2))
        for doc in details["documents"]:
            request(f"{rejected_path}/documents/{doc['id']}/review", 204, token=admin,
                    body={"accepted": True, "reason": "Reviewed new revision."})
        request(rejected_path + "/decision", 204, token=admin, body=dict(approve, applicationRevision=2))
        request(application_path, 403, cookie=cookie)
        request(application_path + "/submit", 403, cookie=cookie, files=replacement)
        login("rejected", source="127.0.0.3")
        browser_application = register_org("browser-applicant", "Browser Applicant", verify=True)
        request(f"/admin/organizations/{browser_application}/decision", 204, token=admin,
                body=dict(action="REJECT", reason="Browser rejection reason."))
        request("/admin/organizations/1/decision", 204, token=admin, body=dict(action="SUSPEND", reason="Fixture suspension."))
        request("/portals/college", 401, token=college)
        request("/portals/student", 401, token=student)
        request("/auth/refresh", 401, cookie=college_cookie, post=True)
        assert [entry["id"] for entry in request("/auth/colleges", 200)[1]] == [2]
        request("/admin/organizations/1/decision", 204, token=admin, body=dict(action="REACTIVATE", reason="Fixture reactivation."))
        request("/auth/refresh", 401, cookie=college_cookie, post=True)
        _, new_cookie = login("college", source="127.0.0.2")
        _, _, refresh = request("/auth/refresh", 200, cookie=new_cookie, post=True)
        rotated = refresh["Set-Cookie"].split(";")[0]
        assert rotated != new_cookie
        request("/auth/refresh", 401, cookie=new_cookie, post=True)
        request("/auth/refresh", 401, cookie=rotated, post=True)
        _, live_cookie = login("college", source="127.0.0.2")
        request("/auth/logout", 204, cookie=live_cookie, post=True)
        request("/auth/refresh", 401, cookie=live_cookie, post=True)
        me = request("/auth/me", 200, token=admin)[1]
        assert me["googleLinked"] and me["passwordAvailable"]
        request(f"/admin/users/{me['id']}/status", 409, token=admin, body=dict(action="SUSPEND", reason="Self attempt."))
        _, audits, _ = request("/admin/audit?size=100", 200, token=admin)
        required_actions = {
            "DOCUMENT_DOWNLOADED", "DOCUMENT_REVIEWED", "ORGANIZATION_APPROVE", "ORGANIZATION_REJECT",
            "ORGANIZATION_SUSPEND", "ORGANIZATION_REACTIVATE", "APPLICATION_RESUBMITTED",
        }
        audit_actions = {entry["action"] for entry in audits["items"]}
        assert required_actions <= audit_actions, sorted(required_actions - audit_actions)
        print("Disposable MySQL upgrade, API authorization and lifecycle checks passed.", flush=True)

        college, _ = login("college", source="127.0.0.2")
        subprocess.run(["node", str(ROOT / "scripts/test-platform-admin-browser.cjs"), str(app_port)],
                       env=dict(os.environ, EXPOSYNC_FIXTURE_PASSWORD=PASSWORD,
                                EXPOSYNC_COLLEGE_INVITE_TOKEN=invitation_token,
                                EXPOSYNC_COLLEGE_COORDINATOR_PASSWORD=COORDINATOR_PASSWORD,
                                EXPOSYNC_INDUSTRY_INVITE_TOKEN=browser_industry_invitation,
                                EXPOSYNC_INDUSTRY_STAFF_PASSWORD=INDUSTRY_STAFF_PASSWORD),
                       check=True, timeout=180)
        stop(app)
        app = start(7)
        wait_for(lambda: request("/health/db", 200), app)
        faculty, _ = login("faculty")
        faculty_departments = request("/college/departments", 200, token=faculty)[1]
        assert [row["id"] for row in faculty_departments] == [department_id]
        scoped_students = request("/college/students", 200, token=faculty)[1]
        assert {row["id"] for row in scoped_students["items"]} == {student_id, pending_student_id}
        request(f"/college/students/{rejected_student_id}", 404, token=faculty)
        request("/college/profile", 403, token=faculty)
        request("/college/coordinators", 403, token=faculty)
        request(f"/verification/students/{rejected_student_id}/approve", 404, token=faculty,
                body={"identityAndEmailVerified": True})
        coordinator_id = int(fixture_sql(
            "SELECT id FROM users WHERE email_normalized='faculty@example.test'"))
        request(f"/college/coordinators/{coordinator_id}/status", 204, token=college,
                body={"active": False}, method="PATCH")
        request("/portals/college", 401, token=faculty)
        request(f"/college/coordinators/{coordinator_id}/status", 204, token=college,
                body={"active": True}, method="PATCH")
        faculty, _ = login("faculty")
        request("/college/overview", 200, token=faculty)
        second, _ = login("second", source="127.0.0.2")
        second_id = request("/auth/me", 200, token=second)[1]["id"]
        def suspend(peer):
            actor, target = peer
            return request(f"/admin/users/{target}/status", (204, 401, 403, 409), token=actor,
                           body=dict(action="SUSPEND", reason="Concurrent admin fixture."))[0]
        with concurrent.futures.ThreadPoolExecutor(max_workers=2) as executor:
            statuses = list(executor.map(suspend, [(admin, second_id), (second, me["id"])]))
        assert statuses.count(204) == 1
        assert fixture_sql("SELECT COUNT(*) FROM users WHERE email_normalized IN ('admin@example.test','second@example.test') AND status='ACTIVE'") == "1"
        print("Concurrent administrator suspension retained one active administrator.", flush=True)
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
