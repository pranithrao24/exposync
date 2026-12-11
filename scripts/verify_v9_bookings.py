"""Phase 3 isolated MySQL + Spring Boot verification for V9 Booking & Approval Management."""
import base64
import concurrent.futures
from datetime import datetime, timedelta, timezone
import hashlib
import http.client
import os
from pathlib import Path
import secrets
import shutil
import socket
import subprocess
import json
import threading
import time

ROOT = Path(__file__).resolve().parents[1]
MYSQL = Path(os.environ.get("EXPOSYNC_TEST_MYSQL_BIN", r"C:\Program Files\MySQL\MySQL Server 8.0\bin"))
WORK = ROOT / ".cache" / ("booking-v9-test-" + secrets.token_hex(6))
PASSWORD = secrets.token_urlsafe(24)
SCHEMA = "booking_v9_fixture"


def free_port():
    with socket.socket() as listener:
        listener.bind(("127.0.0.1", 0))
        return listener.getsockname()[1]


def sql(port, statement):
    command = [MYSQL / "mysql.exe", "--no-defaults", "--protocol=TCP", "-h127.0.0.1", f"-P{port}", "-uroot", "-N"]
    return subprocess.run(command, input=statement, text=True, capture_output=True, check=True, timeout=20).stdout.strip()


def wait_for(callback, service):
    for _ in range(120):
        if service.poll() is not None:
            raise RuntimeError(f"Fixture process exited early. Inspect {WORK}")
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
        collecting = False
        message = bytearray()
        while line := stream.readline():
            upper = line.decode("utf-8", "replace").strip().upper()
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


def api(port, path, expected, *, body=None, token=None, post=False, source="127.0.0.1", method=None):
    connection = http.client.HTTPConnection("127.0.0.1", port, timeout=25, source_address=(source, 0))
    headers = {"X-ExpoSync-Auth": "1"}
    if token:
        headers["Authorization"] = "Bearer " + token
    payload = None
    if body is not None:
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
        db_pass = secrets.token_hex(24)
        mig_pass = secrets.token_hex(24)
        sql(db_port, f"CREATE DATABASE {SCHEMA}; "
                     f"CREATE USER 'fixture'@'127.0.0.1' IDENTIFIED BY '{db_pass}';"
                     f"CREATE USER 'migrator'@'127.0.0.1' IDENTIFIED BY '{mig_pass}';"
                     f"GRANT SELECT, INSERT, UPDATE, DELETE ON {SCHEMA}.* TO 'fixture'@'127.0.0.1';"
                     f"GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX, REFERENCES "
                     f"ON {SCHEMA}.* TO 'migrator'@'127.0.0.1';")

        env = {k: v for k, v in os.environ.items() if not k.startswith(("EXPOSYNC_", "SPRING_"))}
        env.update(
            EXPOSYNC_DB_URL=f"jdbc:mysql://127.0.0.1:{db_port}/{SCHEMA}",
            EXPOSYNC_DB_USERNAME="fixture", EXPOSYNC_DB_PASSWORD=db_pass,
            EXPOSYNC_FLYWAY_USERNAME="migrator", EXPOSYNC_FLYWAY_PASSWORD=mig_pass,
            EXPOSYNC_JWT_SECRET=base64.b64encode(secrets.token_bytes(32)).decode(),
            EXPOSYNC_EMAIL_MODE="development", EXPOSYNC_SMTP_HOST="127.0.0.1",
            EXPOSYNC_SMTP_PORT=str(smtp_port), EXPOSYNC_SMTP_FROM="verification@exposync.test",
            EXPOSYNC_EMAIL_VERIFY_URL="http://localhost:5173/verify-email",
        )

        def start(target):
            with (WORK / f"api-v{target}.log").open("w") as log:
                return subprocess.Popen([java, "-jar", jar, "--spring.profiles.active=dev,mysql",
                                         f"--server.port={app_port}", f"--spring.flyway.target={target}"],
                                        env=env, stdout=log, stderr=subprocess.STDOUT)

        def fixture_sql(statement):
            return sql(db_port, f"USE {SCHEMA}; " + statement)

        def request(path, expected, **options):
            return api(app_port, path, expected, **options)

        def login(email, source="127.0.0.1"):
            _, res, _ = request("/auth/login", 200, source=source, body={"email": email, "password": PASSWORD})
            return res["accessToken"]

        # 1. Start at V8, create realistic multi-tenant organizations, users, departments, opportunities & sessions
        app = start(8)
        wait_for(lambda: request("/health/db", 200), app)
        assert fixture_sql(
            "SELECT GROUP_CONCAT(version ORDER BY installed_rank) FROM flyway_schema_history WHERE success=1"
        ) == "1,2,3,4,5,6,7,8"

        fixture_sql("INSERT INTO organizations (id, kind, name, verified_at) VALUES "
                    "(1, 'COLLEGE', 'VNR Engineering College', UTC_TIMESTAMP()),"
                    "(2, 'COLLEGE', 'Other College', UTC_TIMESTAMP()),"
                    "(3, 'INDUSTRY', 'Edunet Private Limited', UTC_TIMESTAMP()),"
                    "(4, 'INDUSTRY', 'Other Industry', UTC_TIMESTAMP());"
                    "INSERT IGNORE INTO college_profiles (college_id) VALUES (1),(2);"
                    "INSERT IGNORE INTO industry_profiles (industry_id) VALUES (3),(4);"
                    "INSERT INTO college_departments (id, college_id, name, normalized_name, is_active) VALUES "
                    "(10, 1, 'Mechanical Engineering', 'mechanical engineering', TRUE),"
                    "(11, 1, 'Computer Science', 'computer science', TRUE),"
                    "(12, 2, 'Electrical Engineering', 'electrical engineering', TRUE);")

        # Seed first student via auth endpoint to obtain valid password hash, then verify it
        request("/auth/register/student", 202, body={
            "email": "student1@example.test", "password": PASSWORD,
            "displayName": "Aarav Mechanical", "collegeId": 1,
        })
        student1_id = int(fixture_sql("SELECT id FROM users WHERE email_normalized='student1@example.test'"))
        tok = secrets.token_urlsafe(32)
        digest = hashlib.sha256(tok.encode()).hexdigest()
        fixture_sql("INSERT INTO email_verification_tokens (digest, user_id, email_normalized, expires_at) "
                    f"VALUES ('{digest}', {student1_id}, 'student1@example.test', UTC_TIMESTAMP()+INTERVAL 5 MINUTE);")
        request("/auth/email/verify", 204, body={"token": tok})

        def create_user(email, display_name, role, org_id, dept_id=None, roll=None):
            fixture_sql("INSERT INTO users (email_normalized, password_hash, status, email_verified_at) "
                        f"SELECT '{email}', password_hash, 'ACTIVE', UTC_TIMESTAMP() "
                        f"FROM users WHERE id={student1_id};")
            uid = int(fixture_sql(f"SELECT id FROM users WHERE email_normalized='{email}'"))
            fixture_sql(f"INSERT INTO user_roles (user_id, role_id) SELECT {uid}, id FROM roles WHERE code='{role}';")
            if org_id is not None:
                fixture_sql("INSERT INTO account_registrations (user_id, organization_id, display_name, verified_at) "
                            f"VALUES ({uid}, {org_id}, '{display_name}', UTC_TIMESTAMP());")
            if role == "STUDENT":
                d_expr = str(dept_id) if dept_id is not None else "NULL"
                r_expr = f"'{roll}'" if roll else "NULL"
                fixture_sql("INSERT INTO college_student_profiles (student_user_id, college_id, department_id, roll_number) "
                            f"VALUES ({uid}, {org_id}, {d_expr}, {r_expr});")
            elif role == "FACULTY_COORDINATOR":
                fixture_sql("INSERT INTO college_faculty_coordinators (user_id, college_id, department_id, is_active) "
                            f"VALUES ({uid}, {org_id}, {dept_id}, TRUE);")
            elif role in ("INDUSTRY_SUPERVISOR", "INDUSTRY_MENTOR"):
                fixture_sql("INSERT INTO industry_staff (industry_id, user_id, role_code, is_active) "
                            f"VALUES ({org_id}, {uid}, '{role}', TRUE);")
            return uid

        college1_id = create_user("college1@example.test", "VNR College Admin", "COLLEGE_ADMIN", 1)
        college2_id = create_user("college2@example.test", "Other College Admin", "COLLEGE_ADMIN", 2)
        faculty1_id = create_user("faculty1@example.test", "Mech Coordinator", "FACULTY_COORDINATOR", 1, dept_id=10)
        industry1_id = create_user("industry1@example.test", "Edunet Admin", "INDUSTRY_ADMIN", 3)
        industry2_id = create_user("industry2@example.test", "Other Ind Admin", "INDUSTRY_ADMIN", 4)
        ind_sup_id = create_user("indsup@example.test", "Edunet Floor Supervisor", "INDUSTRY_SUPERVISOR", 3)

        # Approve student1 through the real verification endpoint, then configure dept & roll number
        tok_college1 = login("college1@example.test", "127.0.0.2")
        request(f"/verification/students/{student1_id}/approve", 204, token=tok_college1,
                body={"identityAndEmailVerified": True})
        fixture_sql(f"INSERT INTO college_student_profiles (student_user_id, college_id, department_id, roll_number) "
                    f"VALUES ({student1_id}, 1, 10, '22ME001') "
                    f"ON DUPLICATE KEY UPDATE department_id = 10, roll_number = '22ME001';")

        student2_id = create_user("student2@example.test", "Diya Mechanical", "STUDENT", 1, dept_id=10, roll="22ME002")
        student3_id = create_user("student3@example.test", "Kabir CSE", "STUDENT", 1, dept_id=11, roll="22CS003")
        student4_id = create_user("student4@example.test", "Meera Mechanical", "STUDENT", 1, dept_id=10, roll="22ME004")
        student5_id = create_user("student5@example.test", "Rohan Mechanical", "STUDENT", 1, dept_id=10, roll="22ME005")
        student_other_id = create_user("studentother@example.test", "Other Student", "STUDENT", 2, dept_id=12, roll="22EE001")

        # Tokens (using distinct source IPs to avoid auth IP throttling)
        tok_college2 = login("college2@example.test", "127.0.0.3")
        tok_faculty1 = login("faculty1@example.test", "127.0.0.4")
        tok_industry1 = login("industry1@example.test", "127.0.0.5")
        tok_industry2 = login("industry2@example.test", "127.0.0.6")
        tok_ind_sup = login("indsup@example.test", "127.0.0.7")
        tok_student1 = login("student1@example.test", "127.0.0.8")
        tok_student3 = login("student3@example.test", "127.0.0.9")
        tok_student_other = login("studentother@example.test", "127.0.0.10")

        # Seed V8 opportunities & sessions via real V8 APIs
        free_opp = request("/industry/opportunities", 201, token=tok_industry1, body={
            "title": "CNC Manufacturing Plant Visit",
            "exposureType": "INDUSTRIAL_VISIT",
            "description": "Guided tour of precision CNC manufacturing and assembly lines.",
            "deliveryMode": "ON_SITE",
            "location": "Hyderabad Plant 2",
            "pricingType": "FREE",
            "basePrice": 0,
            "currency": "INR",
            "eligibilityCriteria": "Engineering students",
            "safetyNotes": "Safety shoes mandatory",
            "status": "PUBLISHED",
        })[1]
        free_opp_id = free_opp["id"]

        paid_opp = request("/industry/opportunities", 201, token=tok_industry1, body={
            "title": "Embedded Robotics Practical Workshop",
            "exposureType": "PRACTICAL_TRAINING",
            "description": "Hands-on microcontroller diagnostics and industrial PLC integration lab.",
            "deliveryMode": "HYBRID",
            "location": "Edunet Robotics Lab",
            "pricingType": "PAID",
            "basePrice": 500,
            "currency": "INR",
            "eligibilityCriteria": "Final and pre-final year students",
            "safetyNotes": "ESD wrist straps provided",
            "status": "PUBLISHED",
        })[1]
        paid_opp_id = paid_opp["id"]

        draft_opp_id = request("/industry/opportunities", 201, token=tok_industry1, body={
            "title": "Unpublished Draft Exposure",
            "exposureType": "PROFESSIONAL_SHADOWING",
            "description": "Internal draft seminar not yet open to students or colleges.",
            "deliveryMode": "REMOTE",
            "location": "",
            "pricingType": "FREE",
            "basePrice": 0,
            "currency": "INR",
            "status": "DRAFT",
        })[1]["id"]

        now = datetime.now(timezone.utc)
        free_sess_id = request(f"/industry/opportunities/{free_opp_id}/sessions", 201, token=tok_industry1, body={
            "title": "Morning Batch Cap 3",
            "startAt": (now + timedelta(days=5)).isoformat(),
            "endAt": (now + timedelta(days=5, hours=3)).isoformat(),
            "capacity": 3, "pricingType": "FREE", "price": 0, "currency": "INR", "state": "OPEN",
        })[1]["id"]

        conc_sess_id = request(f"/industry/opportunities/{free_opp_id}/sessions", 201, token=tok_industry1, body={
            "title": "Afternoon Batch Cap 2 Concurrency",
            "startAt": (now + timedelta(days=6)).isoformat(),
            "endAt": (now + timedelta(days=6, hours=3)).isoformat(),
            "capacity": 2, "pricingType": "FREE", "price": 0, "currency": "INR", "state": "OPEN",
        })[1]["id"]

        paid_sess_id = request(f"/industry/opportunities/{paid_opp_id}/sessions", 201, token=tok_industry1, body={
            "title": "Paid Robotics Lab Batch",
            "startAt": (now + timedelta(days=7)).isoformat(),
            "endAt": (now + timedelta(days=7, hours=4)).isoformat(),
            "capacity": 5, "pricingType": "PAID", "price": 500, "currency": "INR", "state": "SCHEDULED",
        })[1]["id"]

        cancelled_sess_id = request(f"/industry/opportunities/{free_opp_id}/sessions", 201, token=tok_industry1, body={
            "title": "Cancelled Batch",
            "startAt": (now + timedelta(days=8)).isoformat(),
            "endAt": (now + timedelta(days=8, hours=2)).isoformat(),
            "capacity": 10, "pricingType": "FREE", "price": 0, "currency": "INR", "state": "CANCELLED",
        })[1]["id"]

        # 2. Content-level pre-V9 snapshot, mysqldump backup & restore check
        content_query = (
            "SELECT id, email_normalized, status FROM users ORDER BY id; "
            "SELECT id, kind, name FROM organizations ORDER BY id; "
            "SELECT user_id, organization_id, display_name, verified_at FROM account_registrations ORDER BY user_id; "
            "SELECT college_id, id, name, is_active FROM college_departments ORDER BY id; "
            "SELECT student_user_id, college_id, department_id, roll_number FROM college_student_profiles ORDER BY student_user_id; "
            "SELECT id, industry_id, title, pricing_type, status FROM industry_opportunities ORDER BY id; "
            "SELECT id, opportunity_id, title, capacity, booked_count, pricing_type, price, state FROM exposure_sessions ORDER BY id;"
        )
        v8_content_before = fixture_sql(content_query)
        stop(app)
        app = None

        backup = WORK / "pre-v9.sql"
        local_mysql = ["--no-defaults", "--protocol=TCP", "-h127.0.0.1", f"-P{db_port}", "-uroot"]
        subprocess.run([MYSQL / "mysqldump.exe", *local_mysql, "--single-transaction", "--quick",
                        "--no-tablespaces", "--set-gtid-purged=OFF", "--triggers",
                        f"--result-file={backup}", SCHEMA], check=True, timeout=30)
        assert backup.stat().st_size > 0
        restore = SCHEMA + "_v9_restore"
        sql(db_port, f"CREATE DATABASE {restore}")
        with backup.open("rb") as dump:
            subprocess.run([MYSQL / "mysql.exe", *local_mysql, restore], stdin=dump, check=True, timeout=30)
        assert sql(db_port, f"USE {restore}; {content_query}") == v8_content_before
        assert sql(db_port, f"USE {restore}; SELECT MAX(version) FROM flyway_schema_history WHERE success=1") == "8"
        print("Disposable V8 backup and restore content comparison passed.", flush=True)

        # 3. Apply V9 migration and verify zero data loss across all existing tables
        app = start(9)
        wait_for(lambda: request("/health/db", 200), app)
        assert fixture_sql(
            "SELECT GROUP_CONCAT(version ORDER BY installed_rank) FROM flyway_schema_history WHERE success=1"
        ) == "1,2,3,4,5,6,7,8,9"
        assert fixture_sql(content_query) == v8_content_before
        assert fixture_sql(
            "SELECT COUNT(*) FROM participation_requests; SELECT COUNT(*) FROM bookings; "
            "SELECT COUNT(*) FROM booking_participants; SELECT COUNT(*) FROM booking_status_history;"
        ).splitlines() == ["0", "0", "0", "0"]
        print("V9 migration and existing record-content preservation passed.", flush=True)

        # 4. Authorization boundaries
        request("/student/bookings", 401)
        request("/college/bookings", 401)
        request("/industry/bookings", 401)
        request("/college/bookings", 403, token=tok_student1, body={"opportunityId": free_opp_id, "sessionId": free_sess_id, "participantCount": 1})
        request("/industry/bookings", 403, token=tok_student1)
        request("/student/bookings", 403, token=tok_college1)
        request("/student/participation-requests", 403, token=tok_industry1)

        # Unavailable targets blocked
        request("/student/participation-requests", 404, token=tok_student1, body={
            "opportunityId": draft_opp_id, "reason": "Want to join unpublished draft.",
            "learningObjectives": "Understand industrial systems.", "eligibilityConfirmed": True, "safetyAcknowledged": True,
        })
        request("/student/participation-requests", 409, token=tok_student1, body={
            "opportunityId": free_opp_id, "sessionId": cancelled_sess_id,
            "reason": "Testing cancelled session rejection.",
            "learningObjectives": "Understand CNC tolerances and safety.",
            "eligibilityConfirmed": True, "safetyAcknowledged": True,
        })
        print("Phase 3 authorization and unavailable target guards passed.", flush=True)

        # 5. Student participation request lifecycle
        pr1 = request("/student/participation-requests", 201, token=tok_student1, body={
            "opportunityId": free_opp_id, "sessionId": free_sess_id,
            "reason": "Seeking practical CNC machining exposure in manufacturing operations.",
            "learningObjectives": "Observe CNC calibration, metrology QA and shopfloor safety protocols.",
            "eligibilityConfirmed": True, "safetyAcknowledged": True,
        })[1]
        pr1_id = pr1["id"]
        assert pr1["status"] == "SUBMITTED"

        # Duplicate active request prevented
        request("/student/participation-requests", 409, token=tok_student1, body={
            "opportunityId": free_opp_id, "sessionId": free_sess_id,
            "reason": "Duplicate submission attempt.",
            "learningObjectives": "Observe CNC calibration and QA workflows.",
            "eligibilityConfirmed": True, "safetyAcknowledged": True,
        })

        # Separate opportunity request -> withdraw -> re-submit allowed
        pr_paid = request("/student/participation-requests", 201, token=tok_student1, body={
            "opportunityId": paid_opp_id, "sessionId": paid_sess_id,
            "reason": "Interested in robotics PLC integration hands-on training.",
            "learningObjectives": "Build diagnostic PLC routines under mentor supervision.",
            "eligibilityConfirmed": True, "safetyAcknowledged": True,
        })[1]
        assert request(f"/student/participation-requests/{pr_paid['id']}/withdraw", 200,
                       token=tok_student1, post=True)[1]["status"] == "WITHDRAWN"
        request(f"/student/participation-requests/{pr_paid['id']}/withdraw", 409, token=tok_student1, post=True)

        # Re-submitting after withdraw succeeds
        pr_paid2 = request("/student/participation-requests", 201, token=tok_student1, body={
            "opportunityId": paid_opp_id, "sessionId": paid_sess_id,
            "reason": "Re-submitting after schedule clarification.",
            "learningObjectives": "Build diagnostic PLC routines under mentor supervision.",
            "eligibilityConfirmed": True, "safetyAcknowledged": True,
        })[1]
        assert pr_paid2["status"] == "SUBMITTED"

        # Cross-student / cross-college / faculty department isolation on participation requests
        assert request("/student/participation-requests", 200, token=tok_student_other)[1]["total"] == 0
        assert request("/college/participation-requests", 200, token=tok_college2)[1]["total"] == 0
        request(f"/college/participation-requests/{pr1_id}/decision", 404, token=tok_college2,
                body={"action": "NOMINATE", "remarks": "Cross-college attempt"})

        # CSE student request invisible to Mech faculty coordinator
        pr_cse = request("/student/participation-requests", 201, token=tok_student3, body={
            "opportunityId": free_opp_id, "sessionId": free_sess_id,
            "reason": "CSE interest in industrial automation.",
            "learningObjectives": "Inspect factory SCADA data collection pipelines.",
            "eligibilityConfirmed": True, "safetyAcknowledged": True,
        })[1]
        fac_list = request("/college/participation-requests", 200, token=tok_faculty1)[1]["items"]
        assert any(item["id"] == pr1_id for item in fac_list)
        assert all(item["id"] != pr_cse["id"] for item in fac_list)
        request(f"/college/participation-requests/{pr_cse['id']}/decision", 404, token=tok_faculty1,
                body={"action": "NOMINATE", "remarks": "Outside mech department"})

        # Industry cannot inspect or approve requests before College nomination
        assert request("/industry/participation-requests", 200, token=tok_industry1)[1]["total"] == 0
        request(f"/industry/participation-requests/{pr1_id}/decision", 409, token=tok_industry1,
                body={"action": "APPROVE", "remarks": "Cannot bypass college nomination"})

        # College nominates -> Industry approves -> appears in student's approved endpoint
        assert request(f"/college/participation-requests/{pr1_id}/decision", 200, token=tok_faculty1,
                       body={"action": "UNDER_REVIEW", "remarks": "Checking GPA"})[1]["status"] == "UNDER_REVIEW"
        request(f"/industry/participation-requests/{pr1_id}/decision", 409, token=tok_industry1,
                body={"action": "APPROVE", "remarks": "Still under college review"})
        assert request(f"/college/participation-requests/{pr1_id}/decision", 200, token=tok_college1,
                       body={"action": "NOMINATE", "remarks": "Nominated by placement office"})[1]["status"] == "NOMINATED"
        request(f"/industry/participation-requests/{pr1_id}/decision", 403, token=tok_ind_sup,
                body={"action": "APPROVE", "remarks": "Supervisor forbidden"})
        assert request(f"/industry/participation-requests/{pr1_id}/decision", 200, token=tok_industry1,
                       body={"action": "APPROVE", "remarks": "Approved for batch"})[1]["status"] == "APPROVED"

        approved_prs = request("/student/participation-requests/approved", 200, token=tok_student1)[1]
        assert any(item["id"] == pr1_id for item in approved_prs)
        # Participation approvals never consume seats
        assert fixture_sql(f"SELECT booked_count FROM exposure_sessions WHERE id={free_sess_id}") == "0"
        print("Participation request lifecycle, isolation, and zero-seat-reservation passed.", flush=True)

        # 6. Validate approvedParticipationRequestId against opportunity, session, student & status
        request("/college/bookings", 400, token=tok_college1, body={
            "opportunityId": paid_opp_id, "sessionId": paid_sess_id,
            "departmentId": 10, "participantCount": 1, "approvedParticipationRequestId": pr1_id,
        })
        request("/college/bookings", 400, token=tok_college1, body={
            "opportunityId": free_opp_id, "sessionId": conc_sess_id,
            "departmentId": 10, "participantCount": 1, "approvedParticipationRequestId": pr1_id,
        })
        request("/college/bookings", 400, token=tok_college1, body={
            "opportunityId": free_opp_id, "sessionId": free_sess_id,
            "departmentId": 10, "participantCount": 1, "selectedStudentIds": [student2_id],
            "approvedParticipationRequestId": pr1_id,
        })
        request("/college/bookings", 409, token=tok_college1, body={
            "opportunityId": free_opp_id, "sessionId": free_sess_id,
            "departmentId": 11, "participantCount": 1, "approvedParticipationRequestId": pr_cse["id"],
        })

        # College draft booking -> submit -> seat reservation + group booking + full session
        draft_booking = request("/college/bookings", 201, token=tok_college1, body={
            "opportunityId": free_opp_id, "sessionId": free_sess_id,
            "departmentId": 10, "participantCount": 1,
            "approvedParticipationRequestId": pr1_id, "submitImmediately": False,
        })[1]
        b1_id = draft_booking["id"]
        assert draft_booking["bookingStatus"] == "DRAFT"
        assert draft_booking["paymentStatus"] == "NOT_REQUIRED"
        assert len(draft_booking["participants"]) == 1 and draft_booking["participants"][0]["userId"] == student1_id
        assert fixture_sql(f"SELECT booked_count FROM exposure_sessions WHERE id={free_sess_id}") == "0"

        submitted_b1 = request(f"/college/bookings/{b1_id}/submit", 200, token=tok_college1, post=True)[1]
        assert submitted_b1["bookingStatus"] == "REQUESTED"
        assert submitted_b1["sessionBookedCount"] == 1
        assert [h["toStatus"] for h in submitted_b1["statusHistory"]] == ["DRAFT", "REQUESTED"]

        # Faculty coordinator cannot select CSE student or other college student
        request("/college/bookings", 403, token=tok_faculty1, body={
            "opportunityId": free_opp_id, "sessionId": free_sess_id,
            "departmentId": 10, "participantCount": 1, "selectedStudentIds": [student3_id],
        })
        request("/college/bookings", 400, token=tok_college1, body={
            "opportunityId": free_opp_id, "sessionId": free_sess_id,
            "departmentId": 10, "participantCount": 1, "selectedStudentIds": [student_other_id],
        })

        # Duplicate active allocation on same session prevented
        request("/college/bookings", 409, token=tok_college1, body={
            "opportunityId": free_opp_id, "sessionId": free_sess_id,
            "departmentId": 10, "participantCount": 1, "selectedStudentIds": [student1_id],
        })

        # Group booking filling remaining 2 of 3 seats -> session auto-marks FULL
        group_b2 = request("/college/bookings", 201, token=tok_college1, body={
            "opportunityId": free_opp_id, "sessionId": free_sess_id,
            "departmentId": 11, "participantCount": 2,
            "selectedStudentIds": [student2_id, student3_id], "submitImmediately": True,
        })[1]
        b2_id = group_b2["id"]
        assert group_b2["bookingStatus"] == "REQUESTED"
        assert group_b2["participantCount"] == 2
        assert fixture_sql(f"SELECT CONCAT(booked_count, ':', state) FROM exposure_sessions WHERE id={free_sess_id}") == "3:FULL"

        # Further booking on FULL session rejected
        request("/college/bookings", 409, token=tok_college1, body={
            "opportunityId": free_opp_id, "sessionId": free_sess_id,
            "departmentId": 10, "participantCount": 1, "selectedStudentIds": [student4_id],
        })
        print("Draft, submit, group allocation, duplicate protection & FULL transition passed.", flush=True)

        # 7. Industry confirmation (FREE -> CONFIRMED) & cancellation seat release
        assert request(f"/industry/sessions/{free_sess_id}/bookings", 200, token=tok_ind_sup)[1]
        request(f"/industry/bookings/{b2_id}/confirm", 403, token=tok_ind_sup, body={"remarks": "Supervisor blocked"})
        request(f"/industry/bookings/{b2_id}", 404, token=tok_industry2)

        confirmed_b2 = request(f"/industry/bookings/{b2_id}/confirm", 200, token=tok_industry1,
                               body={"remarks": "Safety briefing ready"})[1]
        assert confirmed_b2["bookingStatus"] == "CONFIRMED"
        assert confirmed_b2["paymentStatus"] == "NOT_REQUIRED"

        # Student sees own booking, cannot view other student's booking, cannot cancel group booking,
        # and does not see fellow group participants' personal details
        assert request(f"/student/bookings/{b1_id}", 200, token=tok_student1)[1]["id"] == b1_id
        request(f"/student/bookings/{b2_id}", 404, token=tok_student1)
        student3_group = request(f"/student/bookings/{b2_id}", 200, token=tok_student3)[1]
        assert student3_group["participantCount"] == 2
        assert len(student3_group["participants"]) == 1
        assert student3_group["participants"][0]["userId"] == student3_id
        student3_list = request("/student/bookings", 200, token=tok_student3)[1]["items"]
        assert all(len(b["participants"]) == 1 and b["participants"][0]["userId"] == student3_id for b in student3_list)
        request(f"/student/bookings/{b2_id}/cancel", 409, token=tok_student3, body={"reason": "Group cancel attempt"})

        # College cancels group booking -> releases 2 seats and restores OPEN
        cancelled_b2 = request(f"/college/bookings/{b2_id}/cancel", 200, token=tok_college1,
                               body={"reason": "Transport rescheduled"})[1]
        assert cancelled_b2["bookingStatus"] == "CANCELLED"
        assert cancelled_b2["sessionBookedCount"] == 1
        assert fixture_sql(f"SELECT CONCAT(booked_count, ':', state) FROM exposure_sessions WHERE id={free_sess_id}") == "1:OPEN"
        # Repeated cancellation rejected cleanly without decrementing seats twice
        request(f"/college/bookings/{b2_id}/cancel", 409, token=tok_college1, body={"reason": "Second cancel"})
        assert fixture_sql(f"SELECT booked_count FROM exposure_sessions WHERE id={free_sess_id}") == "1"

        # Student cancels single-participant booking b1 -> releases last seat (booked_count == 0)
        cancelled_b1 = request(f"/student/bookings/{b1_id}/cancel", 200, token=tok_student1,
                               body={"reason": "Exam overlap"})[1]
        assert cancelled_b1["bookingStatus"] == "CANCELLED"
        assert fixture_sql(f"SELECT booked_count FROM exposure_sessions WHERE id={free_sess_id}") == "0"
        print("FREE confirmation, cross-student isolation, and single-release cancellation passed.", flush=True)

        # 8. PAID booking pricing snapshot & APPROVED (PENDING payment) safeguard + REJECT release
        paid_b = request("/college/bookings", 201, token=tok_college1, body={
            "opportunityId": paid_opp_id, "sessionId": paid_sess_id,
            "departmentId": 10, "participantCount": 2,
            "selectedStudentIds": [student1_id, student2_id], "submitImmediately": True,
        })[1]
        paid_id = paid_b["id"]
        assert paid_b["bookingStatus"] == "REQUESTED"
        assert paid_b["paymentStatus"] == "PENDING"
        assert float(paid_b["perParticipantFee"]) == 500.0
        assert float(paid_b["totalAmount"]) == 1000.0

        # Confirm on PAID booking stops at APPROVED with paymentStatus = PENDING (never fakes SUCCEEDED/CONFIRMED)
        paid_approved = request(f"/industry/bookings/{paid_id}/confirm", 200, token=tok_industry1,
                                body={"remarks": "Seat allocation approved pending payment"})[1]
        assert paid_approved["bookingStatus"] == "APPROVED"
        assert paid_approved["paymentStatus"] == "PENDING"
        request(f"/industry/bookings/{paid_id}/confirm", 409, token=tok_industry1,
                body={"remarks": "Repeated confirm without payment"})

        paid_rejected = request(f"/industry/bookings/{paid_id}/decision", 200, token=tok_industry1,
                                body={"action": "REJECT", "remarks": "Payment window expired"})[1]
        assert paid_rejected["bookingStatus"] == "REJECTED"
        assert fixture_sql(f"SELECT booked_count FROM exposure_sessions WHERE id={paid_sess_id}") == "0"
        print("PAID booking fee snapshot, APPROVED+PENDING gate, and REJECT seat release passed.", flush=True)

        # 9. Concurrent booking race test (5 simultaneous requests for capacity=2 session)
        student_ids = [student1_id, student2_id, student3_id, student4_id, student5_id]

        def attempt_book(idx):
            sid_student = student_ids[idx]
            return api(app_port, "/college/bookings", (201, 409), token=tok_college1, source="127.0.0.1", body={
                "opportunityId": free_opp_id, "sessionId": conc_sess_id,
                "departmentId": 10, "participantCount": 1,
                "selectedStudentIds": [sid_student], "submitImmediately": True,
            })[0]

        with concurrent.futures.ThreadPoolExecutor(max_workers=5) as pool:
            statuses = list(pool.map(attempt_book, range(5)))

        created_count = sum(1 for st in statuses if st == 201)
        conflict_count = sum(1 for st in statuses if st == 409)
        assert created_count == 2 and conflict_count == 3, statuses
        assert fixture_sql(f"SELECT CONCAT(booked_count, ':', state) FROM exposure_sessions WHERE id={conc_sess_id}") == "2:FULL"
        print(f"Concurrent booking verification passed (201x{created_count}, 409x{conflict_count}, booked=2/2).", flush=True)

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
