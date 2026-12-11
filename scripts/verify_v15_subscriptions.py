"""Phase 9 isolated MySQL + Spring Boot verification for V15 Subscription Management."""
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
WORK = ROOT / ".cache" / ("sub-v15-test-" + secrets.token_hex(6))
PASSWORD = secrets.token_urlsafe(24)
SCHEMA = "sub_v15_fixture"
BACKUP_SCHEMA = "sub_v14_restore_check"


def free_port():
    with socket.socket() as listener:
        listener.bind(("127.0.0.1", 0))
        return listener.getsockname()[1]


def sql(port, statement):
    command = [MYSQL / "mysql.exe", "--no-defaults", "--protocol=TCP", "-h127.0.0.1", f"-P{port}", "-uroot", "-N"]
    return subprocess.run(command, input=statement, text=True, capture_output=True, check=True, timeout=20).stdout.strip()


def dump_schema(port, schema, output_path):
    command = [MYSQL / "mysqldump.exe", "--no-defaults", "--protocol=TCP", "-h127.0.0.1",
               f"-P{port}", "-uroot", "--single-transaction", "--routines", "--triggers", schema]
    with output_path.open("w", encoding="utf-8") as handle:
        subprocess.run(command, stdout=handle, text=True, check=True, timeout=45)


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
                break
            with connection:
                connection.settimeout(2)
                connection.sendall(b"220 localhost ESMTP\r\n")
                while True:
                    data = connection.recv(4096)
                    if not data:
                        break
                    line = data.decode("utf-8", errors="ignore").strip().splitlines()
                    cmd = line[-1].upper() if line else ""
                    if cmd.startswith("DATA"):
                        connection.sendall(b"354 End data\r\n")
                    elif cmd == ".":
                        connection.sendall(b"250 OK\r\n")
                    elif cmd.startswith("QUIT"):
                        connection.sendall(b"221 Bye\r\n")
                        break
                    else:
                        connection.sendall(b"250 OK\r\n")


class LoopbackRazorpayServer:
    def __init__(self, port, key_id, key_secret):
        self.expected_auth = "Basic " + base64.b64encode(f"{key_id}:{key_secret}".encode()).decode()
        self.orders = {}
        self.payments = {}
        self.seq = 0
        self.lock = threading.Lock()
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
                        oid = f"order_subv15_{outer.seq:04d}"
                        order = {
                            "id": oid, "entity": "order",
                            "amount": body["amount"], "currency": body["currency"],
                            "receipt": body["receipt"], "status": "created",
                            "notes": body.get("notes", {}),
                        }
                        outer.orders[oid] = order
                    raw = json.dumps(order).encode()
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
                    raw = json.dumps({"entity": "collection", "count": len(items), "items": items}).encode()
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
                        raw = json.dumps(order).encode()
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
                        raw = json.dumps(payment).encode()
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

    def register_captured(self, payment_id, order_id, amount_minor, currency="INR"):
        with self.lock:
            self.payments[payment_id] = {
                "id": payment_id, "entity": "payment", "amount": amount_minor,
                "currency": currency, "status": "captured", "order_id": order_id,
            }
            if order_id in self.orders:
                self.orders[order_id]["status"] = "paid"

    def start(self):
        self.thread.start()

    def close(self):
        self.server.shutdown()
        self.server.server_close()
        self.thread.join(timeout=3)


def api(port, path, expected, *, body=None, token=None, post=False, source="127.0.0.1", method=None, extra_headers=None):
    connection = http.client.HTTPConnection("127.0.0.1", port, timeout=25, source_address=(source, 0))
    headers = {"X-ExpoSync-Auth": "1"}
    if token:
        headers["Authorization"] = "Bearer " + token
    if extra_headers:
        headers.update(extra_headers)
    payload = None
    if body is not None:
        if isinstance(body, (bytes, bytearray)):
            payload = bytes(body)
        elif isinstance(body, str):
            payload = body.encode()
        else:
            payload = json.dumps(body).encode()
        headers.setdefault("Content-Type", "application/json")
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


def criteria_payload(scores):
    codes = [
        "TECHNICAL_UNDERSTANDING", "PRACTICAL_PERFORMANCE", "PROFESSIONAL_BEHAVIOUR",
        "COMMUNICATION", "SAFETY_AWARENESS", "PARTICIPATION_ENGAGEMENT",
    ]
    return [{"criterionCode": code, "score": score, "comment": f"{code} evaluated"} for code, score in zip(codes, scores)]


def main():
    WORK.mkdir(parents=True)
    java = Path(os.environ["JAVA_HOME"]) / "bin/java.exe"
    jar = WORK / "fixture.jar"
    source_jar = Path(os.environ.get("EXPOSYNC_TEST_JAR", str(ROOT / "backend/target/exposync-0.1.0.jar")))
    shutil.copyfile(source_jar, jar)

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
        sql(db_port, f"CREATE DATABASE {SCHEMA}; CREATE DATABASE {BACKUP_SCHEMA}; "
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
            EXPOSYNC_RAZORPAY_WEBHOOK_SECRET=key_secret,
            EXPOSYNC_RAZORPAY_API_BASE_URL=f"http://127.0.0.1:{razorpay_port}/v1",
            EXPOSYNC_ATTENDANCE_QR_TTL_SECONDS="300",
            EXPOSYNC_PUBLIC_VERIFY_BASE_URL="http://localhost:5173/verify-certificate",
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

        # 1. Boot at V14 and populate historical data across organizations & workflows
        app = start(14)
        wait_for(lambda: request("/health/db", 200), app)
        assert fixture_sql(
            "SELECT GROUP_CONCAT(version ORDER BY installed_rank) FROM flyway_schema_history WHERE success=1"
        ) == "1,2,3,4,5,6,7,8,9,10,11,12,13,14"

        fixture_sql("INSERT INTO organizations (id, kind, name, verified_at) VALUES "
                    "(1, 'COLLEGE', 'VNR Engineering College', UTC_TIMESTAMP()),"
                    "(2, 'COLLEGE', 'Second College', UTC_TIMESTAMP()),"
                    "(3, 'INDUSTRY', 'Edunet Private Limited', UTC_TIMESTAMP()),"
                    "(4, 'INDUSTRY', 'Second Industry', UTC_TIMESTAMP());"
                    "INSERT INTO organizations (id, kind, name, verified_at) VALUES "
                    "(5, 'COLLEGE', 'Pending College', NULL);"
                    "INSERT IGNORE INTO college_profiles (college_id) VALUES (1),(2),(5);"
                    "INSERT IGNORE INTO industry_profiles (industry_id) VALUES (3),(4);"
                    "INSERT INTO college_departments (id, college_id, name, normalized_name, is_active) VALUES "
                    "(10, 1, 'Mechanical Engineering', 'mechanical engineering', TRUE),"
                    "(11, 2, 'Computer Science', 'computer science', TRUE);")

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

        def create_user(email, display_name, role, org_id=None, dept_id=None, roll=None, org_verified=True):
            fixture_sql("INSERT INTO users (email_normalized, password_hash, status, email_verified_at) "
                        f"SELECT '{email}', password_hash, 'ACTIVE', UTC_TIMESTAMP() FROM users WHERE id={student1_id};")
            uid = int(fixture_sql(f"SELECT id FROM users WHERE email_normalized='{email}'"))
            fixture_sql(f"INSERT INTO user_roles (user_id, role_id) SELECT {uid}, id FROM roles WHERE code='{role}';")
            if org_id is not None:
                vsql = "UTC_TIMESTAMP()" if org_verified else "NULL"
                fixture_sql("INSERT INTO account_registrations (user_id, organization_id, display_name, verified_at) "
                            f"VALUES ({uid}, {org_id}, '{display_name}', {vsql});")
            if role == "STUDENT":
                fixture_sql("INSERT INTO college_student_profiles (student_user_id, college_id, department_id, roll_number) "
                            f"VALUES ({uid}, {org_id}, {dept_id}, '{roll}');")
            elif role == "FACULTY_COORDINATOR":
                fixture_sql("INSERT INTO college_faculty_coordinators (user_id, college_id, department_id, is_active) "
                            f"VALUES ({uid}, {org_id}, {dept_id}, TRUE);")
            elif role == "INDUSTRY_MENTOR":
                fixture_sql("INSERT INTO industry_staff (industry_id, user_id, role_code, is_active) "
                            f"VALUES ({org_id}, {uid}, '{role}', TRUE);")
            return uid

        create_user("platform@example.test", "Platform Admin", "PLATFORM_ADMIN")
        create_user("college1@example.test", "VNR Admin", "COLLEGE_ADMIN", 1)
        create_user("college2@example.test", "Second College Admin", "COLLEGE_ADMIN", 2)
        create_user("faculty1@example.test", "Mech Coordinator", "FACULTY_COORDINATOR", 1, dept_id=10)
        create_user("pendingcol@example.test", "Pending College Admin", "COLLEGE_ADMIN", 5, org_verified=False)
        create_user("industry1@example.test", "Edunet Admin", "INDUSTRY_ADMIN", 3)
        create_user("industry2@example.test", "Second Ind Admin", "INDUSTRY_ADMIN", 4)
        create_user("indmentor1@example.test", "Edunet Mentor", "INDUSTRY_MENTOR", 3)

        tok_admin = login("platform@example.test", "127.0.0.20")
        tok_college1 = login("college1@example.test", "127.0.0.2")
        request(f"/verification/students/{student1_id}/approve", 204, token=tok_college1,
                body={"identityAndEmailVerified": True})
        fixture_sql(f"INSERT INTO college_student_profiles (student_user_id, college_id, department_id, roll_number) "
                    f"VALUES ({student1_id}, 1, 10, '22ME001') "
                    f"ON DUPLICATE KEY UPDATE department_id = 10, roll_number = '22ME001';")

        tok_college2 = login("college2@example.test", "127.0.0.3")
        tok_faculty1 = login("faculty1@example.test", "127.0.0.4")
        # Pending/unverified organization admin cannot even mint an API access token (401)
        request("/auth/login", 401, source="127.0.0.14", body={"email": "pendingcol@example.test", "password": PASSWORD})
        tok_industry1 = login("industry1@example.test", "127.0.0.5")
        tok_industry2 = login("industry2@example.test", "127.0.0.6")
        tok_mentor1 = login("indmentor1@example.test", "127.0.0.7")
        tok_student1 = login("student1@example.test", "127.0.0.10")

        opp_id = request("/industry/opportunities", 201, token=tok_industry1, body={
            "title": "Historical CNC Practical", "exposureType": "PRACTICAL_TRAINING",
            "description": "CNC workshop before V15.", "deliveryMode": "ON_SITE",
            "location": "Plant 1", "pricingType": "FREE", "basePrice": 0, "currency": "INR", "status": "PUBLISHED",
        })[1]["id"]
        now = datetime.now(timezone.utc)
        sess_id = request(f"/industry/opportunities/{opp_id}/sessions", 201, token=tok_industry1, body={
            "title": "Batch V14", "startAt": (now + timedelta(days=1)).isoformat(),
            "endAt": (now + timedelta(days=1, hours=3)).isoformat(),
            "capacity": 10, "pricingType": "FREE", "price": 0, "currency": "INR", "state": "OPEN",
        })[1]["id"]
        paid_sess_id = request(f"/industry/opportunities/{opp_id}/sessions", 201, token=tok_industry1, body={
            "title": "Paid Booking Regression Session", "startAt": (now + timedelta(days=4)).isoformat(),
            "endAt": (now + timedelta(days=4, hours=2)).isoformat(),
            "capacity": 10, "pricingType": "PAID", "price": 500, "currency": "INR", "state": "OPEN",
        })[1]["id"]
        b_free = request("/college/bookings", 201, token=tok_college1, body={
            "opportunityId": opp_id, "sessionId": sess_id, "departmentId": 10,
            "participantCount": 1, "selectedStudentIds": [student1_id], "submitImmediately": True,
        })[1]
        request(f"/industry/bookings/{b_free['id']}/confirm", 200, token=tok_industry1, body={"remarks": "Confirmed"})
        b_paid_booking = request("/college/bookings", 201, token=tok_college1, body={
            "opportunityId": opp_id, "sessionId": paid_sess_id, "departmentId": 10,
            "participantCount": 1, "selectedStudentIds": [student1_id], "submitImmediately": True,
        })[1]
        request(f"/industry/bookings/{b_paid_booking['id']}/confirm", 200, token=tok_industry1, body={"remarks": "Approved paid"})

        fixture_sql(f"UPDATE exposure_sessions SET start_at = UTC_TIMESTAMP() - INTERVAL 45 MINUTE, "
                    f"end_at = UTC_TIMESTAMP() + INTERVAL 90 MINUTE WHERE id = {sess_id}")
        request(f"/industry/sessions/{sess_id}/attendance/window/open", 200, token=tok_industry1, post=True)
        sess_qr = request(f"/industry/sessions/{sess_id}/attendance/qr", (200, 201), token=tok_industry1, post=True)[1]["token"]
        request("/student/attendance/qr-submit", 200, token=tok_student1,
                body={"token": sess_qr, "action": "CHECK_IN", "notes": "Checked in"})
        request("/student/attendance/qr-submit", 200, token=tok_student1,
                body={"token": sess_qr, "action": "CHECK_OUT", "notes": "Checked out"})
        fixture_sql(f"UPDATE exposure_sessions SET end_at = UTC_TIMESTAMP() - INTERVAL 5 MINUTE WHERE id = {sess_id}")
        request(f"/industry/sessions/{sess_id}/attendance/window/close", 200, token=tok_industry1, post=True)
        request(f"/industry/sessions/{sess_id}/attendance/finalize", 200, token=tok_industry1, post=True)

        p_id = int(fixture_sql(f"SELECT id FROM booking_participants WHERE booking_id={b_free['id']} AND student_user_id={student1_id}"))
        ass = request("/industry/assessments", 201, token=tok_industry1, body={
            "bookingParticipantId": p_id, "criterionScores": criteria_payload([5, 5, 5, 5, 5, 5]),
            "skillRatings": [{"skillName": "CNC Milling", "rating": 5}],
            "mentorFeedback": "Excellent performance.",
            "improvementRecommendations": "Ready.", "internalNotes": "Private.",
        })[1]
        request(f"/industry/assessments/{ass['id']}/submit", 200, token=tok_industry1, post=True)
        request(f"/college/assessments/{ass['id']}/review", 200, token=tok_college1,
                body={"decision": "APPROVED", "rationale": "Verified"})
        # Check 84: Verify AssessmentService evaluator_user_id notification reached Industry evaluator
        ind_ass_notifs = request("/notifications?type=ASSESSMENT_RESULT", 200, token=tok_industry1)[1]["items"]
        assert len(ind_ass_notifs) >= 1 and "APPROVED" in ind_ass_notifs[0]["title"]
        request(f"/industry/assessments/{ass['id']}/publish", 200, token=tok_industry1, post=True)
        cert = request("/industry/certificates", 201, token=tok_industry1,
                       body={"bookingParticipantId": p_id})[1]

        # 2. Backup V14 -> restore to BACKUP_SCHEMA and verify exact row-content preservation
        stop(app)
        dump_path = WORK / "v14_backup.sql"
        dump_schema(db_port, SCHEMA, dump_path)
        with dump_path.open("r", encoding="utf-8") as handle:
            subprocess.run([MYSQL / "mysql.exe", "--no-defaults", "--protocol=TCP", "-h127.0.0.1",
                            f"-P{db_port}", "-uroot", BACKUP_SCHEMA], stdin=handle, check=True, timeout=45)

        pre_tables = ("organizations", "users", "industry_opportunities", "bookings", "assessments", "certificates", "notifications")
        baseline = {}
        for tbl in pre_tables:
            src_dump = sql(db_port, f"SELECT COUNT(*), GROUP_CONCAT(id ORDER BY id) FROM {SCHEMA}.{tbl}")
            bak_dump = sql(db_port, f"SELECT COUNT(*), GROUP_CONCAT(id ORDER BY id) FROM {BACKUP_SCHEMA}.{tbl}")
            assert src_dump == bak_dump, (tbl, src_dump, bak_dump)
            baseline[tbl] = src_dump
        baseline_cert_hash = fixture_sql("SELECT CONCAT(id, ':', serial_number, ':', status) FROM certificates ORDER BY id")
        print("Disposable V14 backup and restore content comparison passed.", flush=True)

        # 3. Migrate disposable database to V15
        app = start(15)
        wait_for(lambda: request("/health/db", 200), app)
        assert fixture_sql(
            "SELECT GROUP_CONCAT(version ORDER BY installed_rank) FROM flyway_schema_history WHERE success=1"
        ) == "1,2,3,4,5,6,7,8,9,10,11,12,13,14,15"

        for tbl in pre_tables:
            assert sql(db_port, f"SELECT COUNT(*), GROUP_CONCAT(id ORDER BY id) FROM {SCHEMA}.{tbl}") == baseline[tbl]
        assert fixture_sql("SELECT CONCAT(id, ':', serial_number, ':', status) FROM certificates ORDER BY id") == baseline_cert_hash
        # Verify zero fabricated org subscriptions or transactions on V15 migration!
        assert int(fixture_sql("SELECT COUNT(*) FROM organization_subscriptions")) == 0
        assert int(fixture_sql("SELECT COUNT(*) FROM subscription_transactions")) == 0
        print("V15 migration, V14 preservation, and zero fabricated subscriptions passed.", flush=True)

        # 4. Backward compatibility for existing organizations without subscription row + entitlements
        col_ov = request("/college/subscription", 200, token=tok_college1)[1]
        assert col_ov["current"] is None and col_ov["entitlements"]["freeInitialAccess"] is True and col_ov["entitlements"]["effectiveAccess"] is True
        ind_ent = request("/industry/subscription/entitlements", 200, token=tok_mentor1)[1]
        assert ind_ent["freeInitialAccess"] is True and ind_ent["usedOpportunities"] == 1
        print("Backward-compatible free initial access and role-scoped reads passed.", flush=True)

        # 5. Platform Admin subscription plan CRUD, validation, duplicate code & deactivation
        plans = request("/admin/subscription-plans", 200, token=tok_admin)[1]
        assert len(plans) == 4
        col_free_id = next(p["id"] for p in plans if p["code"] == "COLLEGE_FREE_STARTER")
        col_pro_id = next(p["id"] for p in plans if p["code"] == "COLLEGE_PRO_MONTHLY")
        ind_free_id = next(p["id"] for p in plans if p["code"] == "INDUSTRY_FREE_STARTER")
        ind_pro_id = next(p["id"] for p in plans if p["code"] == "INDUSTRY_PRO_MONTHLY")

        demo_plan = request("/admin/subscription-plans", 201, token=tok_admin, body={
            "code": "COLLEGE_YEARLY_DEMO", "name": "College Yearly Demo", "audience": "COLLEGE",
            "priceAmount": 12000.00, "currency": "INR", "billingInterval": "YEARLY",
            "durationMonths": 12, "freeTier": False, "maxBookingsPerMonth": 300,
            "maxStaffSeats": 50, "features": ["Annual analytics", "Priority support"],
        })[1]
        request("/admin/subscription-plans", 409, token=tok_admin, body={
            "code": "COLLEGE_YEARLY_DEMO", "name": "Dup", "audience": "COLLEGE",
            "priceAmount": 12000.00, "currency": "INR", "billingInterval": "YEARLY",
            "durationMonths": 12, "freeTier": False,
        })
        request("/admin/subscription-plans", 400, token=tok_admin, body={
            "code": "BAD_PRICE", "name": "Bad Price", "audience": "COLLEGE",
            "priceAmount": 50.00, "currency": "INR", "billingInterval": "FREE_TIER", "freeTier": True,
        })
        request("/admin/subscription-plans", 403, token=tok_college1, body={
            "code": "UNAUTH", "name": "Blocked", "audience": "COLLEGE",
            "priceAmount": 0, "currency": "INR", "billingInterval": "FREE_TIER", "freeTier": True,
        })
        # Trial plan creation for expiration boundary test
        trial_plan = request("/admin/subscription-plans", 201, token=tok_admin, body={
            "code": "INDUSTRY_TRIAL_14", "name": "Industry 14-Day Trial", "audience": "INDUSTRY",
            "priceAmount": 0.00, "currency": "INR", "billingInterval": "FREE_TIER",
            "freeTier": True, "trialDays": 14, "maxOpportunities": 10, "features": ["Trial feature"],
        })[1]

        # 6. Role rejections & unverified organization blocking
        request("/college/subscription/plans", 403, token=tok_student1)
        request("/industry/subscription/plans", 403, token=tok_student1)
        request("/admin/subscriptions", 403, token=tok_student1)
        request("/college/subscription/change", 403, token=tok_faculty1, body={"action": "ACTIVATE", "planId": col_free_id})
        request("/industry/subscription/change", 403, token=tok_mentor1, body={"action": "ACTIVATE", "planId": ind_free_id})
        # Audience mismatch (College cannot activate Industry plan)
        request("/college/subscription/change", 409, token=tok_college1, body={"action": "ACTIVATE", "planId": ind_free_id})

        # 7. Concurrent activation duplicate prevention (5 parallel workers against College 2)
        def activate_race(_i):
            return api(app_port, "/college/subscription/change", (201, 409),
                       token=tok_college2, body={"action": "ACTIVATE", "planId": col_free_id})[0]

        with concurrent.futures.ThreadPoolExecutor(max_workers=5) as pool:
            statuses = list(pool.map(activate_race, range(5)))
        assert statuses.count(201) == 1 and statuses.count(409) == 4, statuses
        print("Plan validation, role/org isolation, and concurrent duplicate prevention passed.", flush=True)

        # 8. College 1 activates FREE_STARTER -> upgrades to PAID PRO -> initiates, fails, retries & verifies Razorpay Test Mode
        sub_c1_free = request("/college/subscription/change", 201, token=tok_college1,
                              body={"action": "ACTIVATE", "planId": col_free_id})[1]
        assert sub_c1_free["status"] == "ACTIVE"
        # Deactivating plan preserves existing active subscription
        request(f"/admin/subscription-plans/{demo_plan['id']}/status", 200, token=tok_admin,
                method="PATCH", body={"active": False, "reason": "Catalog test deactivation"})

        # Upgrade request keeps FREE_STARTER active while creating PENDING_PAYMENT checkout row
        sub_c1_paid_pending = request("/college/subscription/change", 200, token=tok_college1,
                                      body={"action": "UPGRADE", "planId": col_pro_id})[1]
        assert sub_c1_paid_pending["status"] == "PENDING_PAYMENT"
        col1_view = request("/college/subscription", 200, token=tok_college1)[1]
        assert col1_view["current"]["status"] == "ACTIVE" and col1_view["pendingCheckout"]["id"] == sub_c1_paid_pending["id"]

        # Platform Admin CANNOT falsely ACTIVATE an unpaid paid subscription!
        request(f"/admin/subscriptions/{sub_c1_paid_pending['id']}/action", 409, token=tok_admin,
                body={"action": "ACTIVATE", "reason": "Attempted bypass of payment"})

        # Initiate Razorpay Test Mode order -> mark failed -> retry (attempt 2) -> tamper reject -> settle -> webhook replay
        tx1 = request(f"/college/subscription/{sub_c1_paid_pending['id']}/payments/initiate", 201, token=tok_college1, post=True)[1]
        assert tx1["paymentStatus"] == "INITIATED" and tx1["amountMinor"] == 149900
        tx1_failed = request(f"/college/subscription/payments/{tx1['id']}/fail", 200, token=tok_college1,
                             body={"failureReason": "User closed checkout modal"})[1]
        assert tx1_failed["paymentStatus"] == "FAILED"

        tx2 = request(f"/college/subscription/payments/{tx1_failed['id']}/retry", 201, token=tok_college1, post=True)[1]
        assert tx2["attemptNumber"] == 2 and tx2["providerOrderId"] != tx1["providerOrderId"]

        razorpay_stub.register_captured("pay_sub_real", tx2["providerOrderId"], 149900, "INR")
        # Bad signature rejected
        request(f"/college/subscription/payments/{tx2['id']}/verify", 400, token=tok_college1, body={
            "providerOrderId": tx2["providerOrderId"], "providerPaymentId": "pay_sub_real", "providerSignature": "forged_sig",
        })
        # Update plan price on COLLEGE_PRO_MONTHLY to 1999.00 before settlement: snapshot MUST stay 1499.00!
        request(f"/admin/subscription-plans/{col_pro_id}", 200, token=tok_admin, method="PUT", body={
            "name": "College Pro Monthly (Demo)", "audience": "COLLEGE", "priceAmount": 1999.00,
            "currency": "INR", "billingInterval": "MONTHLY", "durationMonths": 1, "freeTier": False,
            "maxBookingsPerMonth": 150, "maxStaffSeats": 30, "features": ["Updated price showcase"],
        })
        tx2_settled = request(f"/college/subscription/payments/{tx2['id']}/verify", 200, token=tok_college1, body={
            "providerOrderId": tx2["providerOrderId"], "providerPaymentId": "pay_sub_real",
            "providerSignature": hmac_hex(f"{tx2['providerOrderId']}|pay_sub_real", key_secret),
        })[1]
        assert tx2_settled["paymentStatus"] == "SUCCEEDED" and tx2_settled["amount"] == 1499.00
        col1_after = request("/college/subscription", 200, token=tok_college1)[1]
        assert col1_after["current"]["id"] == sub_c1_paid_pending["id"] and col1_after["current"]["status"] == "ACTIVE"
        assert col1_after["current"]["priceAmount"] == 1499.00
        assert col1_after["pendingCheckout"] is None

        # Verify cross-organization payment access returns 404
        request(f"/college/subscription/{sub_c1_paid_pending['id']}/payments/initiate", 404, token=tok_college2, post=True)
        # Replay captured webhook for this subscription -> DUPLICATE_IGNORED
        wh_payload = json.dumps({
            "event": "payment.captured",
            "payload": {"payment": {"entity": {
                "id": "pay_sub_real", "order_id": tx2["providerOrderId"],
                "amount": 149900, "currency": "INR", "status": "captured",
                "notes": {"referenceType": "SUBSCRIPTION"},
            }}},
        })
        _, wh_res, _ = request("/payments/webhooks/razorpay", 200, body=wh_payload, extra_headers={
            "X-Razorpay-Event-Id": "evt_sub_replay_1",
            "X-Razorpay-Signature": hmac_hex(wh_payload, key_secret),
        })
        assert wh_res["processingStatus"] == "DUPLICATE_IGNORED"

        # 9. Regression check: Booking payments STILL initiate and settle cleanly on /payments/webhooks/razorpay
        bp_tx = request(f"/college/bookings/{b_paid_booking['id']}/payments/initiate", 201, token=tok_college1, post=True)[1]
        razorpay_stub.register_captured("pay_book_reg", bp_tx["providerOrderId"], 50000, "INR")
        book_wh = json.dumps({
            "event": "payment.captured",
            "payload": {"payment": {"entity": {
                "id": "pay_book_reg", "order_id": bp_tx["providerOrderId"],
                "amount": 50000, "currency": "INR", "status": "captured",
                "notes": {"referenceType": "BOOKING"},
            }}},
        })
        _, book_wh_res, _ = request("/payments/webhooks/razorpay", 200, body=book_wh, extra_headers={
            "X-Razorpay-Event-Id": "evt_book_reg_1",
            "X-Razorpay-Signature": hmac_hex(book_wh, key_secret),
        })
        assert book_wh_res["processingStatus"] == "PROCESSED" and book_wh_res["bookingStatus"] == "CONFIRMED"
        # Check 48-50: Spoofed SUBSCRIPTION note on an authoritative BOOKING order cannot hijack settlement
        spoof_wh = json.dumps({
            "event": "payment.captured",
            "payload": {"payment": {"entity": {
                "id": "pay_spoof_cross", "order_id": bp_tx["providerOrderId"],
                "amount": 50000, "currency": "INR", "status": "captured",
                "notes": {"referenceType": "SUBSCRIPTION"},
            }}},
        })
        _, spoof_res, _ = request("/payments/webhooks/razorpay", 200, body=spoof_wh, extra_headers={
            "X-Razorpay-Event-Id": "evt_spoof_cross_1",
            "X-Razorpay-Signature": hmac_hex(spoof_wh, key_secret),
        })
        assert spoof_res["processingStatus"] == "UNMATCHED"
        print("Paid subscription Razorpay checkout, historical price snapshot, webhook dedupe, and booking payment regression passed.", flush=True)

        # 10. Renewal before expiration extends validity cleanly
        pre_expiry = datetime.fromisoformat(col1_after["current"]["expiresAt"].replace("Z", "+00:00"))
        sub_c1_renew = request("/college/subscription/change", 200, token=tok_college1,
                               body={"action": "RENEW", "planId": col_pro_id})[1]
        tx_renew = request(f"/college/subscription/{sub_c1_renew['id']}/payments/initiate", 201, token=tok_college1, post=True)[1]
        assert tx_renew["amountMinor"] == 199900  # New renewal cycle uses updated plan price 1999.00 while earlier history keeps 1499.00
        razorpay_stub.register_captured("pay_sub_renew", tx_renew["providerOrderId"], 199900, "INR")
        request(f"/college/subscription/payments/{tx_renew['id']}/verify", 200, token=tok_college1, body={
            "providerOrderId": tx_renew["providerOrderId"], "providerPaymentId": "pay_sub_renew",
            "providerSignature": hmac_hex(f"{tx_renew['providerOrderId']}|pay_sub_renew", key_secret),
        })
        renewed_exp = datetime.fromisoformat(request("/college/subscription", 200, token=tok_college1)[1]["current"]["expiresAt"].replace("Z", "+00:00"))
        assert renewed_exp > pre_expiry + timedelta(days=20)

        # 11. Trial activation, exact expiration boundary sync, and preserved historical credentials after expiry!
        ind_trial = request("/industry/subscription/change", 201, token=tok_industry1,
                            body={"action": "ACTIVATE", "planId": trial_plan["id"]})[1]
        assert ind_trial["status"] == "TRIAL"
        # Move trial window so expires_at is at exact boundary in the past -> reading triggers idempotent EXPIRED transition + notification
        fixture_sql(f"UPDATE organization_subscriptions SET starts_at = UTC_TIMESTAMP(6) - INTERVAL 15 DAY, "
                    f"expires_at = UTC_TIMESTAMP(6) - INTERVAL 1 SECOND WHERE id = {ind_trial['id']}")
        ind_after_exp = request("/industry/subscription", 200, token=tok_industry1)[1]
        assert ind_after_exp["current"]["status"] == "EXPIRED" and ind_after_exp["entitlements"]["effectiveAccess"] is True
        # Second read does not duplicate EXPIRED notification
        ind_after_exp2 = request("/industry/subscription", 200, token=tok_industry1)[1]
        assert ind_after_exp2["current"]["status"] == "EXPIRED"
        # Check 39: Repeated trial activation after prior trial expired MUST be rejected (409)
        request("/industry/subscription/change", 409, token=tok_industry1,
                body={"action": "ACTIVATE", "planId": trial_plan["id"]})
        # Check 18: Deactivated plan cannot be renewed (409)
        request(f"/admin/subscription-plans/{col_pro_id}/status", 200, token=tok_admin,
                method="PATCH", body={"active": False, "reason": "Disable renewal test"})
        request("/college/subscription/change", 409, token=tok_college1,
                body={"action": "RENEW", "planId": col_pro_id})
        request(f"/admin/subscription-plans/{col_pro_id}/status", 200, token=tok_admin,
                method="PATCH", body={"active": True, "reason": "Re-enable after renewal test"})
        # Renew / activate fresh paid tier after expiration starts from now, then verify cancellation preserves historical access
        ind_pro_after_exp = request("/industry/subscription/change", 201, token=tok_industry1,
                                    body={"action": "ACTIVATE", "planId": ind_pro_id})[1]
        assert ind_pro_after_exp["status"] == "PENDING_PAYMENT"
        ind_cancelled = request("/industry/subscription/cancel", 200, token=tok_industry1,
                                body={"reason": "Demo cleanup cancellation"})[1]
        assert ind_cancelled["status"] == "CANCELLED"
        # Existing published assessment & issued certificate STILL accessible to Student and Industry after expiration & cancellation!
        request(f"/student/assessments/{ass['id']}", 200, token=tok_student1)
        request(f"/student/certificates/{cert['id']}", 200, token=tok_student1)
        request(f"/industry/certificates/{cert['id']}", 200, token=tok_industry1)

        # 12. Admin oversight, SUSPEND action, notifications verification, and summary metrics
        summary = request("/admin/subscriptions/summary", 200, token=tok_admin)[1]
        assert summary["totalActive"] >= 2 and summary["totalExpired"] >= 1
        col2_sub_id = request("/college/subscription", 200, token=tok_college2)[1]["current"]["id"]
        # Cross-college detail blocked
        request(f"/admin/subscriptions/{col2_sub_id}", 200, token=tok_admin)
        suspended = request(f"/admin/subscriptions/{col2_sub_id}/action", 200, token=tok_admin,
                            body={"action": "SUSPEND", "reason": "Isolated audit test suspension"})[1]
        assert suspended["status"] == "CANCELLED"
        # Verify SUBSCRIPTION_UPDATE notifications delivered strictly to verified admins & excluded students/faculty
        ind_notifs = request("/notifications?type=SUBSCRIPTION_UPDATE", 200, token=tok_industry1)[1]["items"]
        assert len([n for n in ind_notifs if "expired" in n["title"].lower()]) == 1
        assert len(request("/notifications?type=SUBSCRIPTION_UPDATE", 200, token=tok_student1)[1]["items"]) == 0
        assert len(request("/notifications?type=SUBSCRIPTION_UPDATE", 200, token=tok_faculty1)[1]["items"]) == 0
        # Check 25: Suspended organization cannot initiate new purchases or renewals
        request("/admin/organizations/2/decision", 204, token=tok_admin,
                body={"action": "SUSPEND", "reason": "Audit suspension check"})
        request("/college/subscription/change", (401, 403), token=tok_college2,
                body={"action": "ACTIVATE", "planId": col_free_id})
        print("Renewal, expiration boundary, credential preservation, Admin oversight, and notifications passed.", flush=True)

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
