"""Phase 4 isolated MySQL + Spring Boot verification for V10 Payment Management."""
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
WORK = ROOT / ".cache" / ("payment-v10-test-" + secrets.token_hex(6))
PASSWORD = secrets.token_urlsafe(24)
SCHEMA = "payment_v10_fixture"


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
                connection.sendall(b"220 localhost ExpoSync test sink\r\n")
                stream = connection.makefile("rwb")
                while line := stream.readline():
                    cmd = line.decode("utf-8", "replace").strip().upper()
                    if cmd == "QUIT":
                        stream.write(b"221 bye\r\n")
                        stream.flush()
                        return
                    stream.write(b"250 ok\r\n")
                    stream.flush()


class LoopbackRazorpayServer:
    """Isolated local HTTP test stub simulating Razorpay /v1/orders & /v1/payments endpoints."""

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
                elif self.path.startswith("/v1/orders/"):
                    oid = self.path.rsplit("/", 1)[-1]
                    with outer.lock:
                        order = outer.orders.get(oid)
                    if not order:
                        self.send_response(404)
                        self.end_headers()
                        return
                    raw = json.dumps(order).encode()
                    self.send_response(200)
                    self.send_header("Content-Type", "application/json")
                    self.send_header("Content-Length", str(len(raw)))
                    self.end_headers()
                    self.wfile.write(raw)
                elif self.path.startswith("/v1/payments/"):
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

    def register_payment(self, payment_id, order_id, amount, currency="INR", status="captured"):
        with self.lock:
            self.payments[payment_id] = {
                "id": payment_id,
                "order_id": order_id,
                "amount": amount,
                "currency": currency,
                "status": status,
                "method": "upi",
                "error_description": None if status == "captured" else "Test failure",
            }

    def close(self):
        self.server.shutdown()
        self.server.server_close()
        self.thread.join(timeout=3)


def api(port, path, expected, *, body=None, token=None, post=False, source="127.0.0.1", method=None, headers_extra=None, raw_body=None):
    connection = http.client.HTTPConnection("127.0.0.1", port, timeout=25, source_address=(source, 0))
    headers = {"X-ExpoSync-Auth": "1"}
    if token:
        headers["Authorization"] = "Bearer " + token
    if headers_extra:
        headers.update(headers_extra)
    payload = None
    if raw_body is not None:
        payload = raw_body.encode()
        headers["Content-Type"] = "application/json"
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
    smtp_port = free_port()
    razorpay_port = free_port()

    key_id = "rzp_test_" + secrets.token_hex(6)
    key_secret = secrets.token_hex(24)
    webhook_secret = secrets.token_hex(24)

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
            EXPOSYNC_RAZORPAY_WEBHOOK_SECRET=webhook_secret,
            EXPOSYNC_RAZORPAY_API_BASE_URL=f"http://127.0.0.1:{razorpay_port}/v1",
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

        # 1. Initialize V9 fixtures
        app = start(9)
        wait_for(lambda: request("/health/db", 200), app)
        assert fixture_sql(
            "SELECT GROUP_CONCAT(version ORDER BY installed_rank) FROM flyway_schema_history WHERE success=1"
        ) == "1,2,3,4,5,6,7,8,9"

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

        create_user("college1@example.test", "VNR College Admin", "COLLEGE_ADMIN", 1)
        create_user("college2@example.test", "Other College Admin", "COLLEGE_ADMIN", 2)
        create_user("faculty1@example.test", "Mech Coordinator", "FACULTY_COORDINATOR", 1, dept_id=10)
        create_user("industry1@example.test", "Edunet Admin", "INDUSTRY_ADMIN", 3)
        create_user("industry2@example.test", "Other Ind Admin", "INDUSTRY_ADMIN", 4)
        create_user("indsup@example.test", "Edunet Supervisor", "INDUSTRY_SUPERVISOR", 3)

        tok_college1 = login("college1@example.test", "127.0.0.2")
        request(f"/verification/students/{student1_id}/approve", 204, token=tok_college1,
                body={"identityAndEmailVerified": True})
        fixture_sql(f"INSERT INTO college_student_profiles (student_user_id, college_id, department_id, roll_number) "
                    f"VALUES ({student1_id}, 1, 10, '22ME001') "
                    f"ON DUPLICATE KEY UPDATE department_id = 10, roll_number = '22ME001';")

        student2_id = create_user("student2@example.test", "Diya Mechanical", "STUDENT", 1, dept_id=10, roll="22ME002")
        student3_id = create_user("student3@example.test", "Kabir CSE", "STUDENT", 1, dept_id=11, roll="22CS003")

        tok_college2 = login("college2@example.test", "127.0.0.3")
        tok_faculty1 = login("faculty1@example.test", "127.0.0.4")
        tok_industry1 = login("industry1@example.test", "127.0.0.5")
        tok_industry2 = login("industry2@example.test", "127.0.0.6")
        tok_ind_sup = login("indsup@example.test", "127.0.0.7")
        tok_student1 = login("student1@example.test", "127.0.0.8")
        tok_student3 = login("student3@example.test", "127.0.0.9")

        # Seed FREE & PAID published opportunities and sessions
        free_opp_id = request("/industry/opportunities", 201, token=tok_industry1, body={
            "title": "Free Plant Exposure", "exposureType": "INDUSTRIAL_VISIT",
            "description": "Free factory visit for engineering students.",
            "deliveryMode": "ON_SITE", "location": "Hyderabad Plant 1",
            "pricingType": "FREE", "basePrice": 0, "currency": "INR", "status": "PUBLISHED",
        })[1]["id"]
        paid_opp_id = request("/industry/opportunities", 201, token=tok_industry1, body={
            "title": "Paid Robotics Lab Training", "exposureType": "PRACTICAL_TRAINING",
            "description": "Paid hands-on industrial PLC robotics training batch.",
            "deliveryMode": "ON_SITE", "location": "Hyderabad Robotics Lab",
            "pricingType": "PAID", "basePrice": 500, "currency": "INR", "status": "PUBLISHED",
        })[1]["id"]

        now = datetime.now(timezone.utc)
        free_sess_id = request(f"/industry/opportunities/{free_opp_id}/sessions", 201, token=tok_industry1, body={
            "title": "Free Batch", "startAt": (now + timedelta(days=5)).isoformat(),
            "endAt": (now + timedelta(days=5, hours=3)).isoformat(),
            "capacity": 5, "pricingType": "FREE", "price": 0, "currency": "INR", "state": "OPEN",
        })[1]["id"]
        paid_sess_id = request(f"/industry/opportunities/{paid_opp_id}/sessions", 201, token=tok_industry1, body={
            "title": "Paid Batch Cap 10", "startAt": (now + timedelta(days=7)).isoformat(),
            "endAt": (now + timedelta(days=7, hours=4)).isoformat(),
            "capacity": 10, "pricingType": "PAID", "price": 500, "currency": "INR", "state": "OPEN",
        })[1]["id"]

        # Create bookings in V9:
        free_b = request("/college/bookings", 201, token=tok_college1, body={
            "opportunityId": free_opp_id, "sessionId": free_sess_id, "departmentId": 10,
            "participantCount": 1, "selectedStudentIds": [student1_id], "submitImmediately": True,
        })[1]
        free_b_id = free_b["id"]
        request(f"/industry/bookings/{free_b_id}/confirm", 200, token=tok_industry1, body={"remarks": "Free confirmed"})

        paid_b1 = request("/college/bookings", 201, token=tok_college1, body={
            "opportunityId": paid_opp_id, "sessionId": paid_sess_id, "departmentId": 10,
            "participantCount": 2, "selectedStudentIds": [student1_id, student2_id], "submitImmediately": True,
        })[1]
        paid_b1_id = paid_b1["id"]
        request(f"/industry/bookings/{paid_b1_id}/confirm", 200, token=tok_industry1, body={"remarks": "Approved awaiting payment"})

        paid_unapproved = request("/college/bookings", 201, token=tok_college1, body={
            "opportunityId": paid_opp_id, "sessionId": paid_sess_id, "departmentId": 10,
            "participantCount": 1, "selectedStudentIds": [student3_id], "submitImmediately": True,
        })[1]
        paid_unapproved_id = paid_unapproved["id"]  # Stays REQUESTED

        # 2. Content-level pre-V10 backup & restore verification
        content_query = (
            "SELECT id, email_normalized, status FROM users ORDER BY id; "
            "SELECT id, kind, name FROM organizations ORDER BY id; "
            "SELECT id, title, pricing_type, status FROM industry_opportunities ORDER BY id; "
            "SELECT id, opportunity_id, capacity, booked_count, price, state FROM exposure_sessions ORDER BY id; "
            "SELECT id, booking_reference, participant_count, total_amount, booking_status, payment_status FROM bookings ORDER BY id; "
            "SELECT booking_id, student_user_id, is_active FROM booking_participants ORDER BY id; "
            "SELECT booking_id, actor_id, from_status, to_status FROM booking_status_history ORDER BY id;"
        )
        v9_content_before = fixture_sql(content_query)
        stop(app)
        app = None

        backup = WORK / "pre-v10.sql"
        local_mysql = ["--no-defaults", "--protocol=TCP", "-h127.0.0.1", f"-P{db_port}", "-uroot"]
        subprocess.run([MYSQL / "mysqldump.exe", *local_mysql, "--single-transaction", "--quick",
                        "--no-tablespaces", "--set-gtid-purged=OFF", "--triggers",
                        f"--result-file={backup}", SCHEMA], check=True, timeout=30)
        assert backup.stat().st_size > 0
        restore = SCHEMA + "_v10_restore"
        sql(db_port, f"CREATE DATABASE {restore}")
        with backup.open("rb") as dump:
            subprocess.run([MYSQL / "mysql.exe", *local_mysql, restore], stdin=dump, check=True, timeout=30)
        assert sql(db_port, f"USE {restore}; {content_query}") == v9_content_before
        assert sql(db_port, f"USE {restore}; SELECT MAX(version) FROM flyway_schema_history WHERE success=1") == "9"
        print("Disposable V9 backup and restore content comparison passed.", flush=True)

        # 3. Upgrade to V10 and verify record preservation
        app = start(10)
        wait_for(lambda: request("/health/db", 200), app)
        assert fixture_sql(
            "SELECT GROUP_CONCAT(version ORDER BY installed_rank) FROM flyway_schema_history WHERE success=1"
        ) == "1,2,3,4,5,6,7,8,9,10"
        assert fixture_sql(content_query) == v9_content_before
        assert fixture_sql(
            "SELECT COUNT(*) FROM payment_transactions; SELECT COUNT(*) FROM payment_attempts; SELECT COUNT(*) FROM payment_webhook_events;"
        ).splitlines() == ["0", "0", "0"]
        print("V10 migration and existing V9 record-content preservation passed.", flush=True)

        # 4. Eligibility, role isolation & FREE regression checks
        assert request(f"/college/bookings/{free_b_id}/payment", 200, token=tok_college1)[1]["paymentAllowed"] is False
        request(f"/college/bookings/{free_b_id}/payments/initiate", 409, token=tok_college1, post=True)
        request(f"/college/bookings/{paid_unapproved_id}/payments/initiate", 409, token=tok_college1, post=True)
        request(f"/college/bookings/{paid_b1_id}/payments/initiate", 403, token=tok_faculty1, post=True)
        request(f"/college/bookings/{paid_b1_id}/payments/initiate", 403, token=tok_student1, post=True)
        request(f"/college/bookings/{paid_b1_id}/payments/initiate", 404, token=tok_college2, post=True)
        assert request(f"/college/bookings/{paid_b1_id}/payment", 200, token=tok_faculty1)[1]["paymentAllowed"] is False
        assert request(f"/college/bookings/{paid_b1_id}/payment", 200, token=tok_college1)[1]["paymentAllowed"] is True
        print("Payment authorization, FREE rejection, and eligibility guards passed.", flush=True)

        # 5. Concurrent double-initiation protection (2 threads at once -> 1x201, 1x409)
        def init_b1(_):
            return api(app_port, f"/college/bookings/{paid_b1_id}/payments/initiate", (201, 409),
                       token=tok_college1, body={"acknowledgementNote": "Finance approved"})

        with concurrent.futures.ThreadPoolExecutor(max_workers=2) as pool:
            res_init = list(pool.map(init_b1, range(2)))
        created_items = [d for st, d, _ in res_init if st == 201]
        conflict_statuses = [st for st, _, _ in res_init if st == 409]
        assert len(created_items) == 1 and len(conflict_statuses) == 1, res_init
        p1 = created_items[0]
        p1_id = p1["id"]
        assert p1["paymentStatus"] == "INITIATED"
        assert p1["amountMinor"] == 100000
        assert p1["providerKeyId"] == key_id
        print("Concurrent payment initiation guard (201x1, 409x1) passed.", flush=True)

        # 6. Authorized order cannot be marked failed; failed payment retries cleanly
        razorpay_stub.register_payment("pay_inflight_1", p1["providerOrderId"], 100000, "INR", "authorized")
        request(f"/college/payments/{p1_id}/fail", 409, token=tok_college1,
                body={"failureReason": "Client trying to bypass authorized order"})
        razorpay_stub.register_payment("pay_inflight_1", p1["providerOrderId"], 100000, "INR", "failed")

        failed_p1 = request(f"/college/payments/{p1_id}/fail", 200, token=tok_college1,
                            body={"failureReason": "Bank authorization declined"})[1]
        assert failed_p1["paymentStatus"] == "FAILED"
        assert failed_p1["bookingStatus"] == "APPROVED"

        retry_p2 = request(f"/college/payments/{p1_id}/retry", 201, token=tok_college1,
                           body={"acknowledgementNote": "Retrying via corporate UPI"})[1]
        p2_id = retry_p2["id"]
        order_2 = retry_p2["providerOrderId"]
        assert retry_p2["attemptNumber"] == 2 and retry_p2["paymentStatus"] == "INITIATED"
        assert order_2 != p1["providerOrderId"]
        print("Payment failure and retry attempt progression passed.", flush=True)

        # 7. Signature & provider tampering checks + valid settlement -> CONFIRMED without double seat counting
        bad_sig = "0" * 64
        request(f"/college/payments/{p2_id}/verify", 400, token=tok_college1, body={
            "providerOrderId": order_2, "providerPaymentId": "pay_bad_sig", "providerSignature": bad_sig,
        })

        pay_bad_amt = "pay_bad_amt_1"
        razorpay_stub.register_payment(pay_bad_amt, order_2, 50000, "INR", "captured")
        sig_bad_amt = hmac_hex(f"{order_2}|{pay_bad_amt}", key_secret)
        request(f"/college/payments/{p2_id}/verify", 409, token=tok_college1, body={
            "providerOrderId": order_2, "providerPaymentId": pay_bad_amt, "providerSignature": sig_bad_amt,
        })

        pay_valid = "pay_valid_1"
        razorpay_stub.register_payment(pay_valid, order_2, 100000, "INR", "captured")
        sig_valid = hmac_hex(f"{order_2}|{pay_valid}", key_secret)
        seats_before = fixture_sql(f"SELECT booked_count FROM exposure_sessions WHERE id={paid_sess_id}")

        def concurrent_verify(_):
            return api(app_port, f"/college/payments/{p2_id}/verify", 200, token=tok_college1, body={
                "providerOrderId": order_2, "providerPaymentId": pay_valid, "providerSignature": sig_valid,
            })

        with concurrent.futures.ThreadPoolExecutor(max_workers=2) as pool:
            verify_results = list(pool.map(concurrent_verify, range(2)))
        assert all(d["paymentStatus"] == "SUCCEEDED" and d["bookingStatus"] == "CONFIRMED" for _, d, _ in verify_results)
        settled = verify_results[0][1]
        assert settled["settledAt"] is not None
        assert fixture_sql(f"SELECT booked_count FROM exposure_sessions WHERE id={paid_sess_id}") == seats_before

        # Idempotent replay & duplicate post-settlement prevention
        settled_replay = request(f"/college/payments/{p2_id}/verify", 200, token=tok_college1, body={
            "providerOrderId": order_2, "providerPaymentId": pay_valid, "providerSignature": sig_valid,
        })[1]
        assert settled_replay["paymentStatus"] == "SUCCEEDED"
        request(f"/college/bookings/{paid_b1_id}/payments/initiate", 409, token=tok_college1, post=True)
        print("Signature/amount verification, concurrent verify, CONFIRMED transition, and seat preservation passed.", flush=True)

        # 8. Industry visibility & Student privacy redaction checks
        ind_summary = request(f"/industry/bookings/{paid_b1_id}/payment", 200, token=tok_ind_sup)[1]
        assert ind_summary["paymentStatus"] == "SUCCEEDED" and ind_summary["bookingStatus"] == "CONFIRMED"
        request(f"/industry/bookings/{paid_b1_id}/payment", 404, token=tok_industry2)

        stu_list = request("/student/payments", 200, token=tok_student1)[1]["items"]
        assert len(stu_list) == 2
        assert stu_list[0]["paymentStatus"] == "SUCCEEDED"
        assert request("/student/payments?status=SUCCEEDED", 200, token=tok_student1)[1]["total"] == 1
        assert stu_list[0]["providerOrderId"] is None
        assert stu_list[0]["providerPaymentId"] is None
        assert stu_list[0]["acknowledgementNote"] is None
        assert stu_list[0]["initiatedByName"] is None
        assert stu_list[0]["attempts"] == []
        request(f"/student/bookings/{paid_b1_id}/payment", 404, token=tok_student3)
        print("Industry read access and Student redaction/isolation passed.", flush=True)

        # 9. Webhook invalid signature, cancellation-vs-payment reconciliation & webhook deduplication
        request(f"/industry/bookings/{paid_unapproved_id}/confirm", 200, token=tok_industry1, body={"remarks": "Approved"})
        p3 = request(f"/college/bookings/{paid_unapproved_id}/payments/initiate", 201, token=tok_college1, post=True)[1]
        order_3 = p3["providerOrderId"]

        # Cancel booking before late webhook arrives -> seats released!
        request(f"/college/bookings/{paid_unapproved_id}/cancel", 200, token=tok_college1,
                body={"reason": "Student withdrew prior to settlement"})
        seats_after_cancel = fixture_sql(f"SELECT booked_count FROM exposure_sessions WHERE id={paid_sess_id}")

        webhook_body = json.dumps({
            "event": "payment.captured",
            "payload": {
                "payment": {
                    "entity": {
                        "id": "pay_late_webhook_1",
                        "order_id": order_3,
                        "amount": 50000,
                        "currency": "INR",
                        "status": "captured",
                    }
                }
            }
        })
        request("/payments/webhooks/razorpay", 401, raw_body=webhook_body, headers_extra={
            "X-Razorpay-Event-Id": "evt_race_1", "X-Razorpay-Signature": bad_sig,
        })

        valid_wh_sig = hmac_hex(webhook_body, webhook_secret)
        wh_res = request("/payments/webhooks/razorpay", 200, raw_body=webhook_body, headers_extra={
            "X-Razorpay-Event-Id": "evt_race_1", "X-Razorpay-Signature": valid_wh_sig,
        })[1]
        assert wh_res["processingStatus"] == "RECONCILIATION_FLAGGED"
        assert wh_res["reconciliationRequired"] is True
        assert wh_res["bookingStatus"] == "CANCELLED"
        assert fixture_sql(f"SELECT booked_count FROM exposure_sessions WHERE id={paid_sess_id}") == seats_after_cancel

        # Duplicate webhook replay ignored idempotently
        wh_dup = request("/payments/webhooks/razorpay", 200, raw_body=webhook_body, headers_extra={
            "X-Razorpay-Event-Id": "evt_race_1", "X-Razorpay-Signature": valid_wh_sig,
        })[1]
        assert wh_dup["processingStatus"] == "DUPLICATE_IGNORED"

        # Late duplicate capture on earlier FAILED attempt p1_id after p2_id already settled:
        # must flag reconciliation and preserve evidence without overwriting p2_id or failing!
        late_wh_body = json.dumps({
            "event": "payment.captured",
            "payload": {
                "payment": {
                    "entity": {
                        "id": "pay_late_attempt1",
                        "order_id": p1["providerOrderId"],
                        "amount": 100000,
                        "currency": "INR",
                        "status": "captured",
                    }
                }
            }
        })
        late_wh_sig = hmac_hex(late_wh_body, webhook_secret)
        late_wh_res = request("/payments/webhooks/razorpay", 200, raw_body=late_wh_body, headers_extra={
            "X-Razorpay-Event-Id": "evt_late_dup_1", "X-Razorpay-Signature": late_wh_sig,
        })[1]
        assert late_wh_res["processingStatus"] == "RECONCILIATION_FLAGGED"
        assert late_wh_res["reconciliationRequired"] is True
        assert late_wh_res["bookingStatus"] == "CONFIRMED"
        p2_after = request(f"/college/payments/{p2_id}", 200, token=tok_college1)[1]
        assert p2_after["paymentStatus"] == "SUCCEEDED" and p2_after["reconciliationRequired"] is False
        assert p2_after["providerPaymentId"] == pay_valid
        p1_after = request(f"/college/payments/{p1_id}", 200, token=tok_college1)[1]
        assert p1_after["reconciliationRequired"] is True and p1_after["providerPaymentId"] == "pay_late_attempt1"
        print("Webhook HMAC validation, cancellation & duplicate-attempt reconciliation, and deduplication passed.", flush=True)

        completed = True
    finally:
        stop(app)
        stop(db, db_port)
        razorpay_stub.close()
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
