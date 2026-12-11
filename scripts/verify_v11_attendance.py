"""Phase 5 isolated MySQL + Spring Boot verification for V11 Attendance & QR Verification."""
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
MYSQL = Path(os.environ.get("EXPOSYNC_TEST_MYSQL_BIN", r"C:\Program Files\MySQL\MySQL Server 8.0\bin"))
WORK = ROOT / ".cache" / ("attendance-v11-test-" + secrets.token_hex(6))
PASSWORD = secrets.token_urlsafe(24)
SCHEMA = "attendance_v11_fixture"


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


def hmac_hex(payload, secret):
    return hmac.new(secret.encode(), payload.encode(), hashlib.sha256).hexdigest()


class SmtpSink:
    def __init__(self, port):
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
                connection.sendall(b"220 localhost ExpoSync sink\r\n")
                stream = connection.makefile("rwb")
                while line := stream.readline():
                    if line.decode("utf-8", "replace").strip().upper() == "QUIT":
                        stream.write(b"221 bye\r\n")
                        stream.flush()
                        return
                    stream.write(b"250 ok\r\n")
                    stream.flush()


class LoopbackRazorpayServer:
    """Isolated local HTTP test stub used solely to settle the paid fixture booking in V10."""

    def __init__(self, port, key_id, key_secret):
        self.expected_auth = "Basic " + base64.b64encode(f"{key_id}:{key_secret}".encode()).decode()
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
                return json.loads(raw_req)

            def do_POST(self):
                if self.headers.get("Authorization") != outer.expected_auth:
                    self.send_response(401)
                    self.end_headers()
                    return
                body = self._read_json()
                if self.path == "/v1/orders":
                    with outer.lock:
                        outer.seq += 1
                        oid = f"order_att_{outer.seq:04d}"
                        order = {
                            "id": oid, "entity": "order",
                            "amount": body["amount"], "currency": body["currency"],
                            "receipt": body["receipt"], "status": "created",
                        }
                        outer.orders[oid] = order
                    raw = json.dumps(order).encode()
                    self.send_response(200)
                    self.send_header("Content-Type", "application/json")
                    self.send_header("Content-Length", str(len(raw)))
                    self.end_headers()
                    self.wfile.write(raw)
                else:
                    self.send_response(404)
                    self.end_headers()

            def do_GET(self):
                if self.headers.get("Authorization") != outer.expected_auth:
                    self.send_response(401)
                    self.end_headers()
                    return
                if self.path.startswith("/v1/payments/"):
                    pid = self.path.rsplit("/", 1)[-1]
                    with outer.lock:
                        payment = outer.payments.get(pid)
                    if not payment:
                        self.send_response(404)
                        self.end_headers()
                        return
                    raw = json.dumps(payment).encode()
                    self.send_response(200)
                    self.send_header("Content-Type", "application/json")
                    self.send_header("Content-Length", str(len(raw)))
                    self.end_headers()
                    self.wfile.write(raw)
                else:
                    self.send_response(404)
                    self.end_headers()

        self.server = ThreadingHTTPServer(("127.0.0.1", port), Handler)
        self.thread = threading.Thread(target=self.server.serve_forever, daemon=True)

    def start(self):
        self.thread.start()

    def register_captured(self, payment_id, order_id, amount, currency="INR"):
        with self.lock:
            self.payments[payment_id] = {
                "id": payment_id, "order_id": order_id,
                "amount": amount, "currency": currency,
                "status": "captured", "method": "upi", "error_description": None,
            }

    def close(self):
        self.server.shutdown()
        self.server.server_close()
        self.thread.join(timeout=3)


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
    smtp_port = free_port()
    razorpay_port = free_port()

    key_id = "rzp_test_" + secrets.token_hex(6)
    key_secret = secrets.token_hex(24)

    smtp = SmtpSink(smtp_port)
    smtp.start()
    razorpay_stub = LoopbackRazorpayServer(razorpay_port, key_id, key_secret)
    razorpay_stub.start()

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
            EXPOSYNC_RAZORPAY_KEY_ID=key_id,
            EXPOSYNC_RAZORPAY_KEY_SECRET=key_secret,
            EXPOSYNC_RAZORPAY_API_BASE_URL=f"http://127.0.0.1:{razorpay_port}/v1",
            EXPOSYNC_ATTENDANCE_QR_TTL_SECONDS="300",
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

        # 1. Start at V10 and seed realistic multi-tenant bookings & payments
        app = start(10)
        wait_for(lambda: request("/health/db", 200), app)
        assert fixture_sql(
            "SELECT GROUP_CONCAT(version ORDER BY installed_rank) FROM flyway_schema_history WHERE success=1"
        ) == "1,2,3,4,5,6,7,8,9,10"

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
                        f"SELECT '{email}', password_hash, 'ACTIVE', UTC_TIMESTAMP() FROM users WHERE id={student1_id};")
            uid = int(fixture_sql(f"SELECT id FROM users WHERE email_normalized='{email}'"))
            fixture_sql(f"INSERT INTO user_roles (user_id, role_id) SELECT {uid}, id FROM roles WHERE code='{role}';")
            fixture_sql("INSERT INTO account_registrations (user_id, organization_id, display_name, verified_at) "
                        f"VALUES ({uid}, {org_id}, '{display_name}', UTC_TIMESTAMP());")
            if role == "STUDENT":
                fixture_sql("INSERT INTO college_student_profiles (student_user_id, college_id, department_id, roll_number) "
                            f"VALUES ({uid}, {org_id}, {dept_id}, '{roll}');")
            elif role == "FACULTY_COORDINATOR":
                fixture_sql("INSERT INTO college_faculty_coordinators (user_id, college_id, department_id, is_active) "
                            f"VALUES ({uid}, {org_id}, {dept_id}, TRUE);")
            elif role in ("INDUSTRY_SUPERVISOR", "INDUSTRY_MENTOR"):
                fixture_sql("INSERT INTO industry_staff (industry_id, user_id, role_code, is_active) "
                            f"VALUES ({org_id}, {uid}, '{role}', TRUE);")
            return uid

        create_user("college1@example.test", "VNR Admin", "COLLEGE_ADMIN", 1)
        create_user("college2@example.test", "Other Admin", "COLLEGE_ADMIN", 2)
        create_user("faculty1@example.test", "Mech Coordinator", "FACULTY_COORDINATOR", 1, dept_id=10)
        create_user("industry1@example.test", "Edunet Admin", "INDUSTRY_ADMIN", 3)
        create_user("industry2@example.test", "Other Ind Admin", "INDUSTRY_ADMIN", 4)
        create_user("indsup@example.test", "Edunet Supervisor", "INDUSTRY_SUPERVISOR", 3)
        create_user("indmentor@example.test", "Edunet Mentor", "INDUSTRY_MENTOR", 3)

        tok_college1 = login("college1@example.test", "127.0.0.2")
        request(f"/verification/students/{student1_id}/approve", 204, token=tok_college1,
                body={"identityAndEmailVerified": True})
        fixture_sql(f"INSERT INTO college_student_profiles (student_user_id, college_id, department_id, roll_number) "
                    f"VALUES ({student1_id}, 1, 10, '22ME001') "
                    f"ON DUPLICATE KEY UPDATE department_id = 10, roll_number = '22ME001';")

        student2_id = create_user("student2@example.test", "Diya Mechanical", "STUDENT", 1, dept_id=10, roll="22ME002")
        student3_id = create_user("student3@example.test", "Kabir CSE", "STUDENT", 1, dept_id=11, roll="22CS003")
        student4_id = create_user("student4@example.test", "Meera Unpaid", "STUDENT", 1, dept_id=10, roll="22ME004")
        student_other_id = create_user("studentother@example.test", "Other Student", "STUDENT", 2, dept_id=12, roll="22EE001")

        tok_college2 = login("college2@example.test", "127.0.0.3")
        tok_faculty1 = login("faculty1@example.test", "127.0.0.4")
        tok_industry1 = login("industry1@example.test", "127.0.0.5")
        tok_industry2 = login("industry2@example.test", "127.0.0.6")
        tok_ind_sup = login("indsup@example.test", "127.0.0.7")
        tok_ind_mentor = login("indmentor@example.test", "127.0.0.8")
        tok_student1 = login("student1@example.test", "127.0.0.9")
        tok_student2 = login("student2@example.test", "127.0.0.10")
        tok_student3 = login("student3@example.test", "127.0.0.11")
        tok_student4 = login("student4@example.test", "127.0.0.12")
        tok_student_other = login("studentother@example.test", "127.0.0.13")

        # Seed FREE & PAID sessions
        free_opp_id = request("/industry/opportunities", 201, token=tok_industry1, body={
            "title": "Free CNC Visit", "exposureType": "INDUSTRIAL_VISIT",
            "description": "Free CNC manufacturing plant visit.", "deliveryMode": "ON_SITE",
            "location": "Plant 1", "pricingType": "FREE", "basePrice": 0, "currency": "INR", "status": "PUBLISHED",
        })[1]["id"]
        paid_opp_id = request("/industry/opportunities", 201, token=tok_industry1, body={
            "title": "Paid Robotics Lab", "exposureType": "PRACTICAL_TRAINING",
            "description": "Paid hands-on robotics lab workshop.", "deliveryMode": "ON_SITE",
            "location": "Robotics Wing", "pricingType": "PAID", "basePrice": 500, "currency": "INR", "status": "PUBLISHED",
        })[1]["id"]

        now = datetime.now(timezone.utc)
        free_sess_id = request(f"/industry/opportunities/{free_opp_id}/sessions", 201, token=tok_industry1, body={
            "title": "Free Morning Session", "startAt": (now + timedelta(days=2)).isoformat(),
            "endAt": (now + timedelta(days=2, hours=3)).isoformat(),
            "capacity": 10, "pricingType": "FREE", "price": 0, "currency": "INR", "state": "OPEN",
        })[1]["id"]
        paid_sess_id = request(f"/industry/opportunities/{paid_opp_id}/sessions", 201, token=tok_industry1, body={
            "title": "Paid Lab Session", "startAt": (now + timedelta(days=3)).isoformat(),
            "endAt": (now + timedelta(days=3, hours=3)).isoformat(),
            "capacity": 10, "pricingType": "PAID", "price": 500, "currency": "INR", "state": "OPEN",
        })[1]["id"]

        # Bookings: FREE confirmed group (student1 + student2), PAID settled (student3), PAID unpaid (student4), Other college
        free_group = request("/college/bookings", 201, token=tok_college1, body={
            "opportunityId": free_opp_id, "sessionId": free_sess_id, "departmentId": 10,
            "participantCount": 2, "selectedStudentIds": [student1_id, student2_id], "submitImmediately": True,
        })[1]
        request(f"/industry/bookings/{free_group['id']}/confirm", 200, token=tok_industry1, body={"remarks": "Confirmed free"})

        paid_settled = request("/college/bookings", 201, token=tok_college1, body={
            "opportunityId": paid_opp_id, "sessionId": paid_sess_id, "departmentId": 11,
            "participantCount": 1, "selectedStudentIds": [student3_id], "submitImmediately": True,
        })[1]
        request(f"/industry/bookings/{paid_settled['id']}/confirm", 200, token=tok_industry1, body={"remarks": "Approved paid"})
        p_init = request(f"/college/bookings/{paid_settled['id']}/payments/initiate", 201, token=tok_college1, post=True)[1]
        razorpay_stub.register_captured("pay_att_1", p_init["providerOrderId"], 50000, "INR")
        request(f"/college/payments/{p_init['id']}/verify", 200, token=tok_college1, body={
            "providerOrderId": p_init["providerOrderId"],
            "providerPaymentId": "pay_att_1",
            "providerSignature": hmac_hex(f"{p_init['providerOrderId']}|pay_att_1", key_secret),
        })

        paid_unpaid = request("/college/bookings", 201, token=tok_college1, body={
            "opportunityId": paid_opp_id, "sessionId": paid_sess_id, "departmentId": 10,
            "participantCount": 1, "selectedStudentIds": [student4_id], "submitImmediately": True,
        })[1]
        request(f"/industry/bookings/{paid_unpaid['id']}/confirm", 200, token=tok_industry1, body={"remarks": "Approved unpaid"})

        other_college_b = request("/college/bookings", 201, token=tok_college2, body={
            "opportunityId": free_opp_id, "sessionId": free_sess_id, "departmentId": 12,
            "participantCount": 1, "selectedStudentIds": [student_other_id], "submitImmediately": True,
        })[1]
        request(f"/industry/bookings/{other_college_b['id']}/confirm", 200, token=tok_industry1, body={"remarks": "Other confirmed"})

        # 2. Backup V10 -> restore -> verify V11 migration & full V10 content preservation
        content_query = (
            "SELECT id, email_normalized, status FROM users ORDER BY id; "
            "SELECT id, booking_reference, participant_count, booking_status, payment_status FROM bookings ORDER BY id; "
            "SELECT id, booking_id, student_user_id, is_active FROM booking_participants ORDER BY id; "
            "SELECT id, payment_reference, booking_id, amount_minor, status FROM payment_transactions ORDER BY id; "
            "SELECT id, opportunity_id, booked_count, state FROM exposure_sessions ORDER BY id;"
        )
        v10_before = fixture_sql(content_query)
        stop(app)
        app = None

        backup = WORK / "pre-v11.sql"
        local_mysql = ["--no-defaults", "--protocol=TCP", "-h127.0.0.1", f"-P{db_port}", "-uroot"]
        subprocess.run([MYSQL / "mysqldump.exe", *local_mysql, "--single-transaction", "--quick",
                        "--no-tablespaces", "--set-gtid-purged=OFF", "--triggers",
                        f"--result-file={backup}", SCHEMA], check=True, timeout=30)
        assert backup.stat().st_size > 0
        restore = SCHEMA + "_v11_restore"
        sql(db_port, f"CREATE DATABASE {restore}")
        with backup.open("rb") as dump:
            subprocess.run([MYSQL / "mysql.exe", *local_mysql, restore], stdin=dump, check=True, timeout=30)
        assert sql(db_port, f"USE {restore}; {content_query}") == v10_before
        assert sql(db_port, f"USE {restore}; SELECT MAX(CAST(version AS UNSIGNED)) FROM flyway_schema_history WHERE success=1") == "10"
        print("Disposable V10 backup and restore content comparison passed.", flush=True)

        app = start(11)
        wait_for(lambda: request("/health/db", 200), app)
        assert fixture_sql(
            "SELECT GROUP_CONCAT(version ORDER BY installed_rank) FROM flyway_schema_history WHERE success=1"
        ) == "1,2,3,4,5,6,7,8,9,10,11"
        assert fixture_sql(content_query) == v10_before
        print("V11 migration and V10 record-content preservation passed.", flush=True)

        # 3. Eligibility, Role Permissions & Tenant Isolation checks
        unpaid_list = request("/student/attendance", 200, token=tok_student4)[1]["items"]
        assert len(unpaid_list) == 1 and unpaid_list[0]["eligibleForAttendance"] is False
        request(f"/student/bookings/{paid_unpaid['id']}/attendance/qr?sessionId={paid_sess_id}", 409, token=tok_student4)
        request(f"/student/bookings/{paid_unpaid['id']}/attendance/qr?sessionId={paid_sess_id}", 409, token=tok_student4, post=True)

        # Mentor read-only; Supervisor cannot finalize; Other industry gets 404
        request(f"/industry/sessions/{free_sess_id}/attendance", 200, token=tok_ind_mentor)
        request(f"/industry/sessions/{free_sess_id}/attendance/window/open", 403, token=tok_ind_mentor, post=True)
        request(f"/industry/sessions/{free_sess_id}/attendance", 404, token=tok_industry2)

        # Faculty coordinator (Mech) sees Mech students only, not CSE student3 or Other College student_other
        fac_records = request("/college/attendance", 200, token=tok_faculty1)[1]["records"]["items"]
        assert all(r["studentUserId"] in (student1_id, student2_id, student4_id) for r in fac_records)
        col1_records = request("/college/attendance", 200, token=tok_college1)[1]["records"]["items"]
        assert any(r["studentUserId"] == student3_id for r in col1_records)
        assert all(r["studentUserId"] != student_other_id for r in col1_records)
        request(f"/college/bookings/{other_college_b['id']}/attendance", 404, token=tok_college1)
        print("Eligibility, role permissions, and cross-institution isolation passed.", flush=True)

        # 4. Session Timing Guards, Window Open, Session QR Generation, Regeneration, Revocation & Hash Storage
        # Future sessions (>30m ahead) block window open & finalization
        request(f"/industry/sessions/{free_sess_id}/attendance/window/open", 409, token=tok_ind_sup, post=True)
        request(f"/industry/sessions/{free_sess_id}/attendance/finalize", 409, token=tok_industry1, post=True)
        fixture_sql(f"UPDATE exposure_sessions SET start_at = UTC_TIMESTAMP() - INTERVAL 30 MINUTE, "
                    f"end_at = UTC_TIMESTAMP() + INTERVAL 90 MINUTE WHERE id IN ({free_sess_id}, {paid_sess_id})")

        request(f"/industry/sessions/{free_sess_id}/attendance/qr", 409, token=tok_ind_sup, post=True)
        win = request(f"/industry/sessions/{free_sess_id}/attendance/window/open", 200, token=tok_ind_sup, post=True)[1]
        assert win["status"] == "OPEN"

        qr1 = request(f"/industry/sessions/{free_sess_id}/attendance/qr", 201, token=tok_ind_sup, post=True)[1]
        tok1 = qr1["token"]
        assert tok1 and len(tok1) >= 32
        # Confirm ONLY SHA-256 digest is persisted in DB (raw token never stored!)
        assert fixture_sql(f"SELECT COUNT(*) FROM attendance_qr_tokens WHERE token_digest = '{tok1}'") == "0"
        expected_digest = hashlib.sha256(tok1.encode()).hexdigest()
        assert fixture_sql(f"SELECT COUNT(*) FROM attendance_qr_tokens WHERE token_digest = '{expected_digest}'") == "1"

        # Regenerate -> revokes tok1, issues tok2
        qr2 = request(f"/industry/sessions/{free_sess_id}/attendance/qr/regenerate", 201, token=tok_ind_sup, post=True)[1]
        tok2 = qr2["token"]
        assert tok2 != tok1
        request("/student/attendance/qr-submit", 409, token=tok_student1, body={"token": tok1, "action": "CHECK_IN"})
        # Cross-type token misuse blocked (SESSION_QR rejected on verify-qr)
        request(f"/industry/sessions/{free_sess_id}/attendance/verify-qr", 400, token=tok_ind_sup,
                body={"token": tok2, "action": "CHECK_IN"})

        # Unrelated student (student3 not booked in free_sess_id) cannot submit SESSION_QR
        request("/student/attendance/qr-submit", 403, token=tok_student3, body={"token": tok2, "action": "CHECK_IN"})

        # Cannot check out before checking in
        request("/student/attendance/qr-submit", 409, token=tok_student2, body={"token": tok2, "action": "CHECK_OUT"})

        # Concurrent QR check-in by same student (student1) across 2 threads -> 1x200, 1x409, single DB row!
        def concurrent_checkin(_):
            return api(app_port, "/student/attendance/qr-submit", (200, 409), token=tok_student1,
                       body={"token": tok2, "action": "CHECK_IN"})

        with concurrent.futures.ThreadPoolExecutor(max_workers=2) as pool:
            res_chk = list(pool.map(concurrent_checkin, range(2)))
        assert sum(1 for st, _, _ in res_chk if st == 200) == 1
        assert sum(1 for st, _, _ in res_chk if st == 409) == 1
        assert fixture_sql(
            f"SELECT COUNT(*) FROM attendance_records WHERE session_id={free_sess_id} AND student_user_id={student1_id}"
        ) == "1"

        # Duplicate check-in rejected; valid CHECK_OUT transitions CHECKED_IN -> CHECKED_OUT
        request("/student/attendance/qr-submit", 409, token=tok_student1, body={"token": tok2, "action": "CHECK_IN"})
        chk_out = request("/student/attendance/qr-submit", 200, token=tok_student1, body={"token": tok2, "action": "CHECK_OUT"})[1]
        assert chk_out["attendanceStatus"] == "CHECKED_OUT"

        # Expired token rejected
        fixture_sql(f"UPDATE attendance_qr_tokens SET expires_at = UTC_TIMESTAMP(6) - INTERVAL 10 SECOND WHERE token_digest = '{hashlib.sha256(tok2.encode()).hexdigest()}'")
        request("/student/attendance/qr-submit", 409, token=tok_student2, body={"token": tok2, "action": "CHECK_IN"})

        # Revoke works cleanly
        request(f"/industry/sessions/{free_sess_id}/attendance/qr/revoke", 200, token=tok_ind_sup, post=True)
        print("Session QR issuance, hash storage, regeneration, concurrency, and expiry checks passed.", flush=True)

        # 5. Participant QR (Method 2) on settled PAID booking (student3) & read-only GET behavior
        request(f"/industry/sessions/{paid_sess_id}/attendance/window/open", 200, token=tok_industry1, post=True)
        pre_meta = request(f"/student/bookings/{paid_settled['id']}/attendance/qr?sessionId={paid_sess_id}", 200, token=tok_student3)[1]
        assert pre_meta.get("token") is None and pre_meta["revoked"] is True
        p_qr1 = request(f"/student/bookings/{paid_settled['id']}/attendance/qr?sessionId={paid_sess_id}", 200, token=tok_student3, post=True)[1]
        assert p_qr1.get("token") and len(p_qr1["token"]) >= 32
        get_meta = request(f"/student/bookings/{paid_settled['id']}/attendance/qr?sessionId={paid_sess_id}", 200, token=tok_student3)[1]
        assert get_meta.get("token") is None and get_meta["revoked"] is False
        # GET status did not revoke p_qr1; refresh rotates & revokes p_qr1
        p_qr2 = request(f"/student/bookings/{paid_settled['id']}/attendance/qr/refresh?sessionId={paid_sess_id}", 200, token=tok_student3, post=True)[1]
        # Refreshed token invalidates prior participant QR; PARTICIPANT_QR rejected on student session submit
        request("/student/attendance/qr-submit", 400, token=tok_student3, body={"token": p_qr2["token"], "action": "CHECK_IN"})
        request(f"/industry/sessions/{paid_sess_id}/attendance/verify-qr", 409, token=tok_ind_sup,
                body={"token": p_qr1["token"], "action": "CHECK_IN"})
        v_in = request(f"/industry/sessions/{paid_sess_id}/attendance/verify-qr", 200, token=tok_ind_sup,
                       body={"token": p_qr2["token"], "action": "CHECK_IN"})[1]
        assert v_in["verified"] is True and v_in["attendanceStatus"] == "CHECKED_IN"
        v_out = request(f"/industry/sessions/{paid_sess_id}/attendance/verify-qr", 200, token=tok_ind_sup,
                        body={"token": p_qr2["token"], "action": "CHECK_OUT"})[1]
        assert v_out["attendanceStatus"] == "CHECKED_OUT"

        # Student privacy: student1 cannot fetch student2's attendance detail
        s1_items = request("/student/attendance", 200, token=tok_student1)[1]["items"]
        s2_items = request("/student/attendance", 200, token=tok_student2)[1]["items"]
        request(f"/student/attendance/{s2_items[0]['id']}", 404, token=tok_student1)
        assert request(f"/student/attendance/{s1_items[0]['id']}", 200, token=tok_student1)[1]["attendanceStatus"] == "CHECKED_OUT"
        print("Participant QR verification on settled paid booking and student privacy passed.", flush=True)

        # 6. Manual marking, audit trail preservation, closure & finalization
        roster_free = request(f"/industry/sessions/{free_sess_id}/attendance", 200, token=tok_ind_sup)[1]["roster"]["items"]
        s2_roster_id = next(item["id"] for item in roster_free if item["studentUserId"] == student2_id)
        s_other_roster_id = next(item["id"] for item in roster_free if item["studentUserId"] == student_other_id)
        marked = request(f"/industry/attendance/{s2_roster_id}/manual", 200, token=tok_ind_sup,
                         body={"targetStatus": "CHECKED_IN", "reason": "Verified arrival at gate register."})[1]
        assert marked["attendanceStatus"] == "CHECKED_IN"
        corrected = request(f"/industry/attendance/{s2_roster_id}/manual", 200, token=tok_ind_sup,
                            body={"targetStatus": "ABSENT", "reason": "Student departed early without approval."})[1]
        assert corrected["attendanceStatus"] == "ABSENT"
        assert [e["eventType"] for e in corrected["auditHistory"]] == ["MANUAL_MARKED", "MANUAL_CORRECTED"]
        request(f"/industry/attendance/{s2_roster_id}/correction-decision", 409, token=tok_industry1,
                body={"decision": "APPROVED", "reason": "No pending student correction request."})

        # Leave student_other in CHECKED_IN state to confirm finalization does NOT auto-verify incomplete check-ins
        request(f"/industry/attendance/{s_other_roster_id}/manual", 200, token=tok_ind_sup,
                body={"targetStatus": "CHECKED_IN", "reason": "Checked in manually; did not check out."})

        # Close window blocks new QR submissions; premature finalize before session end_at rejected (409)
        closed_win = request(f"/industry/sessions/{free_sess_id}/attendance/window/close", 200, token=tok_ind_sup, post=True)[1]
        assert closed_win["status"] == "CLOSED"
        request(f"/industry/sessions/{free_sess_id}/attendance/finalize", 409, token=tok_industry1, post=True)
        fixture_sql(f"UPDATE exposure_sessions SET end_at = UTC_TIMESTAMP() - INTERVAL 5 MINUTE WHERE id IN ({free_sess_id}, {paid_sess_id})")

        # Unresolved APPROVED unpaid booking on paid_sess_id blocks finalization (409)
        request(f"/industry/sessions/{paid_sess_id}/attendance/window/close", 200, token=tok_industry1, post=True)
        request(f"/industry/sessions/{paid_sess_id}/attendance/finalize", 409, token=tok_industry1, post=True)

        # Supervisor blocked from finalizing; Industry Admin finalizes free_sess_id cleanly after end_at
        request(f"/industry/sessions/{free_sess_id}/attendance/finalize", 403, token=tok_ind_sup, post=True)
        booked_before = fixture_sql(f"SELECT booked_count FROM exposure_sessions WHERE id={free_sess_id}")
        final_win = request(f"/industry/sessions/{free_sess_id}/attendance/finalize", 200, token=tok_industry1, post=True)[1]
        assert final_win["status"] == "FINALIZED"
        assert fixture_sql(f"SELECT booked_count FROM exposure_sessions WHERE id={free_sess_id}") == booked_before
        assert fixture_sql(f"SELECT state FROM exposure_sessions WHERE id={free_sess_id}") == "COMPLETED"
        assert fixture_sql(f"SELECT booking_status FROM bookings WHERE id={free_group['id']}") == "COMPLETED"
        # Student1 (CHECKED_OUT) -> VERIFIED; student2 stays ABSENT; student_other stays CHECKED_IN with audit entry; actorName redacted
        s1_detail = request(f"/student/attendance/{s1_items[0]['id']}", 200, token=tok_student1)[1]
        assert s1_detail["attendanceStatus"] == "VERIFIED"
        assert all("@" not in e["actorName"] and e["actorName"] in ("Student", "Attendance Finalization", "Industry Representative")
                   for e in s1_detail["auditHistory"])
        s_other_list = request("/student/attendance", 200, token=tok_student_other)[1]["items"]
        s_other_detail = request(f"/student/attendance/{s_other_list[0]['id']}", 200, token=tok_student_other)[1]
        assert s_other_detail["attendanceStatus"] == "CHECKED_IN"
        assert any(e["eventType"] == "FINALIZATION_INCOMPLETE_CHECKIN" for e in s_other_detail["auditHistory"])

        # Finalized lock prevents subsequent manual edits or duplicate finalization
        request(f"/industry/attendance/{s2_roster_id}/manual", 409, token=tok_industry1,
                body={"targetStatus": "VERIFIED", "reason": "Post-finalization edit attempt"})
        request(f"/industry/sessions/{free_sess_id}/attendance/finalize", 409, token=tok_industry1, post=True)
        print("Manual audit history, window closure, finalization, and booking/session completion passed.", flush=True)

        completed = True
    finally:
        stop(app)
        stop(db, db_port)
        razorpay_stub.close()
        smtp.close()
        if completed:
            def _clear_readonly(func, path, _exc):
                os.chmod(path, 0o700)
                func(path)

            for attempt in range(30):
                try:
                    shutil.rmtree(WORK, onerror=_clear_readonly)
                    break
                except PermissionError:
                    if attempt == 29:
                        raise
                    time.sleep(1)


if __name__ == "__main__":
    main()
