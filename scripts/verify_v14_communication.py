"""Phase 8 isolated MySQL + Spring Boot verification for V14 Messaging, Notifications & Reviews."""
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
WORK = ROOT / ".cache" / ("comm-v14-test-" + secrets.token_hex(6))
PASSWORD = secrets.token_urlsafe(24)
SCHEMA = "comm_v14_fixture"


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
            def log_message(self, fmt, *args):
                pass

            def _read_json(self):
                if "chunked" in (self.headers.get("Transfer-Encoding") or "").lower():
                    chunks = bytearray()
                    while True:
                        size_line = self.rfile.readline().strip()
                        if not size_line:
                            continue
                        size = int(size_line.split(b";")[0], 16)
                        if size == 0:
                            self.rfile.readline()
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
                if self.path == "/v1/orders":
                    body = self._read_json()
                    with outer.lock:
                        outer.seq += 1
                        oid = f"order_v14_{outer.seq:06d}"
                        order = {
                            "id": oid, "entity": "order", "amount": body["amount"],
                            "currency": body["currency"], "receipt": body["receipt"], "status": "created",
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
                parts = self.path.strip("/").split("/")
                if len(parts) == 3 and parts[:2] == ["v1", "orders"]:
                    order = outer.orders.get(parts[2])
                    if order:
                        raw = json.dumps(order).encode()
                        self.send_response(200)
                        self.send_header("Content-Type", "application/json")
                        self.send_header("Content-Length", str(len(raw)))
                        self.end_headers()
                        self.wfile.write(raw)
                        return
                elif len(parts) == 4 and parts[:2] == ["v1", "orders"] and parts[3] == "payments":
                    items = [p for p in outer.payments.values() if p["order_id"] == parts[2]]
                    raw = json.dumps({"entity": "collection", "count": len(items), "items": items}).encode()
                    self.send_response(200)
                    self.send_header("Content-Type", "application/json")
                    self.send_header("Content-Length", str(len(raw)))
                    self.end_headers()
                    self.wfile.write(raw)
                    return
                elif len(parts) == 3 and parts[:2] == ["v1", "payments"]:
                    payment = outer.payments.get(parts[2])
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

        # 1. Start at V13 and create multi-tenant fixtures + historical completed/incomplete records
        app = start(13)
        wait_for(lambda: request("/health/db", 200), app)
        assert fixture_sql(
            "SELECT GROUP_CONCAT(version ORDER BY installed_rank) FROM flyway_schema_history WHERE success=1"
        ) == "1,2,3,4,5,6,7,8,9,10,11,12,13"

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

        def create_user(email, display_name, role, org_id=None, dept_id=None, roll=None):
            fixture_sql("INSERT INTO users (email_normalized, password_hash, status, email_verified_at) "
                        f"SELECT '{email}', password_hash, 'ACTIVE', UTC_TIMESTAMP() FROM users WHERE id={student1_id};")
            uid = int(fixture_sql(f"SELECT id FROM users WHERE email_normalized='{email}'"))
            fixture_sql(f"INSERT INTO user_roles (user_id, role_id) SELECT {uid}, id FROM roles WHERE code='{role}';")
            if org_id is not None:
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

        admin_id = create_user("platform@example.test", "Platform Admin", "PLATFORM_ADMIN")
        college1_id = create_user("college1@example.test", "VNR Admin", "COLLEGE_ADMIN", 1)
        college2_id = create_user("college2@example.test", "Other Admin", "COLLEGE_ADMIN", 2)
        faculty1_id = create_user("faculty1@example.test", "Mech Coordinator", "FACULTY_COORDINATOR", 1, dept_id=10)
        faculty_cs_id = create_user("facultycs@example.test", "CS Coordinator", "FACULTY_COORDINATOR", 1, dept_id=11)
        industry1_id = create_user("industry1@example.test", "Edunet Admin", "INDUSTRY_ADMIN", 3)
        industry2_id = create_user("industry2@example.test", "Other Ind Admin", "INDUSTRY_ADMIN", 4)
        ind_sup_id = create_user("indsup@example.test", "Edunet Supervisor", "INDUSTRY_SUPERVISOR", 3)
        mentor1_id = create_user("indmentor1@example.test", "Assigned Mentor", "INDUSTRY_MENTOR", 3)
        mentor2_id = create_user("indmentor2@example.test", "Unassigned Mentor", "INDUSTRY_MENTOR", 3)

        tok_admin = login("platform@example.test", "127.0.0.20")
        tok_college1 = login("college1@example.test", "127.0.0.2")
        request(f"/verification/students/{student1_id}/approve", 204, token=tok_college1,
                body={"identityAndEmailVerified": True})
        fixture_sql(f"INSERT INTO college_student_profiles (student_user_id, college_id, department_id, roll_number) "
                    f"VALUES ({student1_id}, 1, 10, '22ME001') "
                    f"ON DUPLICATE KEY UPDATE department_id = 10, roll_number = '22ME001';")

        student2_id = create_user("student2@example.test", "Diya Unverified", "STUDENT", 1, dept_id=10, roll="22ME002")
        student3_id = create_user("student3@example.test", "Kabir CS", "STUDENT", 1, dept_id=11, roll="22CS003")
        student4_id = create_user("student4@example.test", "Meera Unpaid", "STUDENT", 1, dept_id=11, roll="22CS004")

        tok_college2 = login("college2@example.test", "127.0.0.3")
        tok_faculty1 = login("faculty1@example.test", "127.0.0.4")
        tok_faculty_cs = login("facultycs@example.test", "127.0.0.16")
        tok_industry1 = login("industry1@example.test", "127.0.0.5")
        tok_industry2 = login("industry2@example.test", "127.0.0.6")
        tok_ind_sup = login("indsup@example.test", "127.0.0.7")
        tok_mentor1 = login("indmentor1@example.test", "127.0.0.8")
        tok_mentor2 = login("indmentor2@example.test", "127.0.0.9")
        tok_student1 = login("student1@example.test", "127.0.0.10")
        tok_student2 = login("student2@example.test", "127.0.0.11")
        tok_student3 = login("student3@example.test", "127.0.0.12")
        tok_student4 = login("student4@example.test", "127.0.0.13")

        free_opp_id = request("/industry/opportunities", 201, token=tok_industry1, body={
            "title": "Free CNC Practical", "exposureType": "PRACTICAL_TRAINING",
            "description": "Free CNC workshop.", "deliveryMode": "ON_SITE",
            "location": "Plant 1", "pricingType": "FREE", "basePrice": 0, "currency": "INR", "status": "PUBLISHED",
        })[1]["id"]
        now = datetime.now(timezone.utc)
        free_sess_id = request(f"/industry/opportunities/{free_opp_id}/sessions", 201, token=tok_industry1, body={
            "title": "Free Batch 1", "startAt": (now + timedelta(days=1)).isoformat(),
            "endAt": (now + timedelta(days=1, hours=3)).isoformat(),
            "capacity": 10, "pricingType": "FREE", "price": 0, "currency": "INR", "state": "OPEN",
        })[1]["id"]
        paid_sess_id = request(f"/industry/opportunities/{free_opp_id}/sessions", 201, token=tok_industry1, body={
            "title": "Paid Batch 2", "startAt": (now + timedelta(days=2)).isoformat(),
            "endAt": (now + timedelta(days=2, hours=3)).isoformat(),
            "capacity": 10, "pricingType": "PAID", "price": 500, "currency": "INR", "state": "OPEN",
        })[1]["id"]
        extra_paid_sess_id = request(f"/industry/opportunities/{free_opp_id}/sessions", 201, token=tok_industry1, body={
            "title": "Extra Paid Future Session", "startAt": (now + timedelta(days=5)).isoformat(),
            "endAt": (now + timedelta(days=5, hours=2)).isoformat(),
            "capacity": 10, "pricingType": "PAID", "price": 500, "currency": "INR", "state": "OPEN",
        })[1]["id"]

        # Free group booking (student1 completes, student2 stays CHECKED_IN incomplete)
        b_free = request("/college/bookings", 201, token=tok_college1, body={
            "opportunityId": free_opp_id, "sessionId": free_sess_id, "departmentId": 10,
            "participantCount": 2, "selectedStudentIds": [student1_id, student2_id], "submitImmediately": True,
        })[1]
        request(f"/industry/bookings/{b_free['id']}/confirm", 200, token=tok_industry1, body={"remarks": "Confirmed free"})

        # Paid booking (student3 paid settled & completed; student4 stays unsettled in extra_paid_sess_id)
        b_paid = request("/college/bookings", 201, token=tok_college1, body={
            "opportunityId": free_opp_id, "sessionId": paid_sess_id, "departmentId": 11,
            "participantCount": 1, "selectedStudentIds": [student3_id], "submitImmediately": True,
        })[1]
        request(f"/industry/bookings/{b_paid['id']}/confirm", 200, token=tok_industry1, body={"remarks": "Approved paid"})
        p_init = request(f"/college/bookings/{b_paid['id']}/payments/initiate", 201, token=tok_college1, post=True)[1]
        razorpay_stub.register_captured("pay_v14_pre", p_init["providerOrderId"], 50000, "INR")
        request(f"/college/payments/{p_init['id']}/verify", 200, token=tok_college1, body={
            "providerOrderId": p_init["providerOrderId"], "providerPaymentId": "pay_v14_pre",
            "providerSignature": hmac_hex(f"{p_init['providerOrderId']}|pay_v14_pre", key_secret),
        })
        b_unpaid = request("/college/bookings", 201, token=tok_college1, body={
            "opportunityId": free_opp_id, "sessionId": extra_paid_sess_id, "departmentId": 11,
            "participantCount": 1, "selectedStudentIds": [student4_id], "submitImmediately": True,
        })[1]
        request(f"/industry/bookings/{b_unpaid['id']}/confirm", 200, token=tok_industry1, body={"remarks": "Awaiting payment"})

        fixture_sql(f"UPDATE exposure_sessions SET start_at = UTC_TIMESTAMP() - INTERVAL 45 MINUTE, "
                    f"end_at = UTC_TIMESTAMP() + INTERVAL 90 MINUTE WHERE id IN ({free_sess_id}, {paid_sess_id})")
        qr_tokens = {}
        for sid, stu_list in ((free_sess_id, [tok_student1, tok_student2]), (paid_sess_id, [tok_student3])):
            request(f"/industry/sessions/{sid}/attendance/window/open", 200, token=tok_ind_sup, post=True)
            qr = request(f"/industry/sessions/{sid}/attendance/qr", 201, token=tok_ind_sup, post=True)[1]["token"]
            qr_tokens[sid] = qr
            for ts in stu_list:
                request("/student/attendance/qr-submit", 200, token=ts, body={"token": qr, "action": "CHECK_IN"})
        request("/student/attendance/qr-submit", 200, token=tok_student1, body={
            "token": qr_tokens[free_sess_id],
            "action": "CHECK_OUT",
        })
        request("/student/attendance/qr-submit", 200, token=tok_student3, body={
            "token": qr_tokens[paid_sess_id],
            "action": "CHECK_OUT",
        })
        fixture_sql(f"UPDATE exposure_sessions SET end_at = UTC_TIMESTAMP() - INTERVAL 5 MINUTE WHERE id IN ({free_sess_id}, {paid_sess_id})")
        for sid in (free_sess_id, paid_sess_id):
            request(f"/industry/sessions/{sid}/attendance/window/close", 200, token=tok_ind_sup, post=True)
            request(f"/industry/sessions/{sid}/attendance/finalize", 200, token=tok_industry1, post=True)
        request(f"/industry/sessions/{free_sess_id}/mentors", 201, token=tok_ind_sup, body={"mentorUserId": mentor1_id})

        # 2. Disposable V13 backup, restoration check & V14 migration
        dump = WORK / "v13-backup.sql"
        with dump.open("w", encoding="utf-8") as handle:
            subprocess.run([MYSQL / "mysqldump.exe", "--no-defaults", "--protocol=TCP", "-h127.0.0.1",
                            f"-P{db_port}", "-uroot", "--single-transaction", "--routines", "--triggers", SCHEMA],
                           stdout=handle, check=True, timeout=30)
        stop(app)

        content_query = ("SELECT GROUP_CONCAT(id, ':', booking_status, ':', payment_status ORDER BY id SEPARATOR '|') FROM bookings; "
                         "SELECT GROUP_CONCAT(id, ':', status ORDER BY id SEPARATOR '|') FROM attendance_records;")
        v13_before = fixture_sql(content_query)

        restore_schema = SCHEMA + "_restore"
        sql(db_port, f"CREATE DATABASE {restore_schema};")
        with dump.open("r", encoding="utf-8") as handle:
            subprocess.run([MYSQL / "mysql.exe", "--no-defaults", "--protocol=TCP", "-h127.0.0.1",
                            f"-P{db_port}", "-uroot", restore_schema], stdin=handle, check=True, timeout=30)
        assert sql(db_port, f"USE {restore_schema}; " + content_query) == v13_before
        print("Disposable V13 backup and restore content comparison passed.", flush=True)

        app = start(14)
        wait_for(lambda: request("/health/db", 200), app)
        assert fixture_sql(
            "SELECT GROUP_CONCAT(version ORDER BY installed_rank) FROM flyway_schema_history WHERE success=1"
        ).endswith(",13,14")
        assert fixture_sql(content_query) == v13_before
        # Confirm zero backfilled historical notifications on V14 install
        assert int(fixture_sql("SELECT COUNT(*) FROM notifications")) == 0
        print("V14 migration, V13 preservation, and zero fabricated history passed.", flush=True)

        # 3. Module A: Authorized Messaging, College-Mediation, Read/Unread & Concurrency
        # Platform Admin blocked from all messaging routes
        request("/student/messages/conversations", 403, token=tok_admin)
        request("/college/messages/conversations", 403, token=tok_admin)
        request("/industry/messages/conversations", 403, token=tok_admin)
        request("/messages/conversations/1", 403, token=tok_admin)

        # Student submits participation request on future paid session -> Student can ONLY message College, NOT Industry directly
        pr = request("/student/participation-requests", 201, token=tok_student1, body={
            "opportunityId": free_opp_id, "sessionId": extra_paid_sess_id,
            "reason": "Interested in automation workflow.", "learningObjectives": "Understand PLC & CAD setup.",
            "eligibilityConfirmed": True, "safetyAcknowledged": True,
        })[1]
        request("/student/messages/conversations", 403, token=tok_student1, body={
            "recipientUserId": industry1_id, "contextType": "PARTICIPATION_REQUEST", "contextId": pr["id"],
            "subject": "Bypass college", "initialMessage": "Direct message attempt to industry.",
        })
        request("/student/messages/conversations", 403, token=tok_student1, body={
            "recipientUserId": industry1_id, "contextType": "OPPORTUNITY", "contextId": free_opp_id,
            "subject": "Cold inquiry", "initialMessage": "Student cold inquiry.",
        })
        conv_pr = request("/student/messages/conversations", 201, token=tok_student1, body={
            "recipientUserId": faculty1_id, "contextType": "PARTICIPATION_REQUEST", "contextId": pr["id"],
            "subject": "Question on PR", "initialMessage": "Please review my PLC request.", "clientRequestId": "pr-init-1",
        })[1]
        assert conv_pr["unreadCount"] == 0  # Sender's own message is NOT unread

        # Duplicate conversation in same context & pair rejected (409)
        request("/student/messages/conversations", 409, token=tok_student1, body={
            "recipientUserId": faculty1_id, "contextType": "PARTICIPATION_REQUEST", "contextId": pr["id"],
            "subject": "Duplicate thread", "initialMessage": "Duplicate conversation check.",
        })

        # Unrelated college/dept/mentor blocked
        request(f"/messages/conversations/{conv_pr['id']}", 404, token=tok_college2)
        request(f"/messages/conversations/{conv_pr['id']}", 404, token=tok_faculty_cs)
        request(f"/messages/conversations/{conv_pr['id']}", 404, token=tok_mentor2)

        # Faculty receives unreadCount == 1 + INCOMING_MESSAGE notification; reply via idempotent clientRequestId
        assert request("/college/messages/unread-count", 200, token=tok_faculty1)[1]["unreadMessagesCount"] == 1
        assert request("/notifications/summary", 200, token=tok_faculty1)[1]["unreadCount"] >= 1
        m1 = request(f"/messages/conversations/{conv_pr['id']}/messages", 201, token=tok_faculty1, body={
            "body": "Reviewing your mechanical department details today.", "clientRequestId": "fac-reply-1",
        })[1]
        m1_dup = request(f"/messages/conversations/{conv_pr['id']}/messages", 201, token=tok_faculty1, body={
            "body": "Reviewing your mechanical department details today.", "clientRequestId": "fac-reply-1",
        })[1]
        assert m1["id"] == m1_dup["id"]
        # Reusing same clientRequestId with altered content rejected (409)
        request(f"/messages/conversations/{conv_pr['id']}/messages", 409, token=tok_faculty1, body={
            "body": "Altered payload on duplicate clientRequestId!", "clientRequestId": "fac-reply-1",
        })
        # Check 27: faculty1 replying did NOT silently mark student1's prior incoming message read!
        assert request("/college/messages/unread-count", 200, token=tok_faculty1)[1]["unreadMessagesCount"] == 1
        assert request("/student/messages/unread-count", 200, token=tok_student1)[1]["unreadMessagesCount"] == 1
        # Check 27: student1 sending a reply without marking read still keeps m1 unread!
        request(f"/messages/conversations/{conv_pr['id']}/messages", 201, token=tok_student1, body={
            "body": "Thanks, checking back shortly.",
        })
        assert request("/student/messages/unread-count", 200, token=tok_student1)[1]["unreadMessagesCount"] == 1
        read_res = request(f"/messages/conversations/{conv_pr['id']}/read", 200, token=tok_student1, post=True)[1]
        assert read_res["unreadCount"] == 0
        read_idem = request(f"/messages/conversations/{conv_pr['id']}/read", 200, token=tok_student1, post=True)[1]
        assert read_idem["unreadCount"] == 0

        # Booking context conversation: assigned mentor1 allowed vs unassigned mentor2 rejected; immediate revocation check
        conv_bk = request("/college/messages/conversations", 201, token=tok_faculty1, body={
            "recipientUserId": mentor1_id, "contextType": "BOOKING", "contextId": b_free["id"],
            "subject": "Mentor coordination", "initialMessage": "Aarav has completed batch paperwork.",
        })[1]
        request(f"/messages/conversations/{conv_bk['id']}", 200, token=tok_mentor1)
        request(f"/messages/conversations/{conv_bk['id']}", 404, token=tok_mentor2)
        request(f"/messages/conversations/{conv_bk['id']}/messages", 400, token=tok_mentor1, body={"body": "   "})
        request(f"/messages/conversations/{conv_bk['id']}/messages", 400, token=tok_mentor1, body={"body": "x" * 2001})

        # Unassigning mentor1 takes effect immediately on conversation access; reassign restores it
        request(f"/industry/sessions/{free_sess_id}/mentors/{mentor1_id}", 204, token=tok_ind_sup, method="DELETE")
        request(f"/messages/conversations/{conv_bk['id']}", 403, token=tok_mentor1)
        request(f"/industry/sessions/{free_sess_id}/mentors", 201, token=tok_ind_sup, body={"mentorUserId": mentor1_id})
        request(f"/messages/conversations/{conv_bk['id']}", 200, token=tok_mentor1)

        # Concurrent sends + markRead
        def send_concurrent(idx):
            return request(f"/messages/conversations/{conv_bk['id']}/messages", 201, token=tok_faculty1,
                           body={"body": f"Concurrent message #{idx}", "clientRequestId": f"conc-{idx}"})[1]["id"]

        with concurrent.futures.ThreadPoolExecutor(max_workers=3) as pool:
            futs = [pool.submit(send_concurrent, 1), pool.submit(send_concurrent, 2),
                    pool.submit(request, f"/messages/conversations/{conv_bk['id']}/read", 200, token=tok_mentor1, post=True)]
            for f in futs:
                f.result()
        msgs_page = request(f"/messages/conversations/{conv_bk['id']}/messages", 200, token=tok_mentor1)[1]
        assert msgs_page["totalElements"] >= 3
        print("Authorized messaging, College-mediation, idempotency, unread tracking, and concurrency passed.", flush=True)

        # 4. Module B: Event-Driven Notifications & Deduplication on Live Post-V14 Business Transitions
        # Participation request nominate -> industry approve
        request(f"/college/participation-requests/{pr['id']}/decision", 200, token=tok_faculty1,
                body={"action": "NOMINATE", "remarks": "Recommended"})
        request(f"/industry/participation-requests/{pr['id']}/decision", 200, token=tok_industry1,
                body={"action": "APPROVE", "remarks": "Accepted into future batch"})
        stu_notifs = request("/notifications?type=PARTICIPATION_REQUEST&size=20", 200, token=tok_student1)[1]["items"]
        assert len(stu_notifs) >= 2

        # Paid booking payment failure + verified payment settlement + duplicate webhook deduplication!
        p2 = request(f"/college/bookings/{b_unpaid['id']}/payments/initiate", 201, token=tok_college1, post=True)[1]
        request(f"/college/payments/{p2['id']}/fail", 200, token=tok_college1,
                body={"failureReason": "Card timeout in checkout"})
        fail_notifs = request("/notifications?type=PAYMENT_UPDATE&size=20", 200, token=tok_college1)[1]["items"]
        assert any("did not complete" in n["description"] for n in fail_notifs)

        p3 = request(f"/college/payments/{p2['id']}/retry", 201, token=tok_college1, post=True)[1]
        razorpay_stub.register_captured("pay_v14_hook", p3["providerOrderId"], 50000, "INR")
        wh_body = json.dumps({
            "event": "payment.captured",
            "payload": {"payment": {"entity": {
                "id": "pay_v14_hook", "order_id": p3["providerOrderId"],
                "amount": 50000, "currency": "INR", "status": "captured",
            }}},
        })
        wh_sig = hmac_hex(wh_body, key_secret)
        request("/payments/webhooks/razorpay", 200, body=wh_body,
                extra_headers={"X-Razorpay-Event-Id": "evt_v14_1", "X-Razorpay-Signature": wh_sig})
        # Replay webhook -> DUPLICATE_IGNORED & zero duplicate notification created!
        request("/payments/webhooks/razorpay", 200, body=wh_body,
                extra_headers={"X-Razorpay-Event-Id": "evt_v14_1", "X-Razorpay-Signature": wh_sig})
        assert int(fixture_sql(f"SELECT COUNT(*) FROM notifications WHERE recipient_user_id={student4_id} AND event_key='bk-paid-conf-{b_unpaid['id']}'")) == 1
        assert int(fixture_sql(f"SELECT COUNT(*) FROM notifications WHERE recipient_user_id={college1_id} AND event_key='pay-ok-{p3['id']}'")) == 1

        # Cross-user notification access -> 404; markRead + markAllRead
        stu4_notif_id = request("/notifications", 200, token=tok_student4)[1]["items"][0]["id"]
        request(f"/notifications/{stu4_notif_id}/read", 404, token=tok_student1, post=True)
        assert request(f"/notifications/{stu4_notif_id}/read", 200, token=tok_student4, post=True)[1]["read"] is True
        request("/notifications/read-all", 200, token=tok_student1, post=True)
        assert request("/notifications/summary", 200, token=tok_student1)[1]["unreadCount"] == 0
        print("Event-driven notifications, recipient privacy, and webhook deduplication passed.", flush=True)

        # 5. Module C: Verified Reviews, Duplicate Lock, Industry Response/Reporting & Admin Moderation
        elig1 = request("/student/reviews/eligible", 200, token=tok_student1)[1]
        assert len(elig1) == 1 and elig1[0]["bookingId"] == b_free["id"]
        assert request("/student/reviews/eligible", 200, token=tok_student2)[1] == []  # CHECKED_IN incomplete excluded

        # Unverified (student2) & unsettled/non-completed bookings rejected cleanly (409)
        request("/student/reviews", 409, token=tok_student2, body={
            "bookingId": b_free["id"], "rating": 5, "comment": "Attempting review without VERIFIED attendance.",
        })
        request("/student/reviews", 409, token=tok_student4, body={
            "bookingId": b_unpaid["id"], "rating": 5, "comment": "Attempting review before session attendance completion.",
        })

        # Concurrent duplicate review submissions by student1 -> 201 x 1, 409 x 1
        with concurrent.futures.ThreadPoolExecutor(max_workers=2) as pool:
            r_futs = [
                pool.submit(request, "/student/reviews", (201, 409), token=tok_student1,
                            body={"bookingId": b_free["id"], "rating": 5,
                                  "comment": "Hands-on CNC machining training with strong safety standards."}),
                pool.submit(request, "/student/reviews", (201, 409), token=tok_student1,
                            body={"bookingId": b_free["id"], "rating": 4,
                                  "comment": "Duplicate concurrent attempt for same completed participation."}),
            ]
            r_codes = sorted(f.result()[0] for f in r_futs)
        assert r_codes == [201, 409], r_codes

        # student3 (CS, paid completed verified) submits rating 2
        rev3 = request("/student/reviews", 201, token=tok_student3, body={
            "bookingId": b_paid["id"], "rating": 2,
            "comment": "Paid batch scheduling delayed equipment calibration session.",
        })[1]
        rev1 = request("/student/reviews", 200, token=tok_student1)[1]["page"]["items"][0]

        # Update rev1 rating 5 -> 4 -> summary average = (4 + 2) / 2 = 3.00
        request(f"/student/reviews/{rev1['id']}", 200, token=tok_student1, method="PUT", body={
            "rating": 4, "comment": "Updated review: good supervision with slight morning queue.",
        })
        summary_disc = request(f"/opportunities/{free_opp_id}/reviews", 200, token=tok_student2)[1]
        assert summary_disc["summary"]["averageRating"] == 3.0 and summary_disc["summary"]["totalReviews"] == 2
        assert summary_disc["summary"]["distribution"]["4"] == 1 and summary_disc["summary"]["distribution"]["2"] == 1
        # Discovery privacy: student name masked, zero email/rollNumber/moderationReason
        disc_json = json.dumps(summary_disc)
        assert "A*** M***" in disc_json and "student1@example.test" not in disc_json and "22ME001" not in disc_json

        # Cross-student edit rejected (404); Mentor respond/report rejected (403)
        request(f"/student/reviews/{rev1['id']}", 404, token=tok_student3, method="PUT", body={
            "rating": 1, "comment": "Cross-student tamper attempt.",
        })
        request(f"/industry/reviews/{rev3['id']}/response", 403, token=tok_mentor1,
                body={"responseText": "Mentor attempting official reply."})
        request(f"/industry/reviews/{rev3['id']}/report", 403, token=tok_mentor1,
                body={"reason": "Mentor attempting report."})

        # Industry Admin responds & reports rev3 -> REPORTED stays counted in averages until Platform Admin decides!
        request(f"/industry/reviews/{rev3['id']}/response", 200, token=tok_industry1,
                body={"responseText": "Thank you; we added calibration benches for upcoming batches."})
        rep_res = request(f"/industry/reviews/{rev3['id']}/report", 200, token=tok_industry1,
                          body={"reason": "Disputing scheduling statement for moderation review."})[1]
        assert rep_res["moderationStatus"] == "REPORTED" and rep_res["reportCount"] == 1
        request(f"/industry/reviews/{rev3['id']}/report", 409, token=tok_industry1,
                body={"reason": "Duplicate report attempt."})
        assert request(f"/industries/{3}/rating-summary", 200, token=tok_student1)[1]["averageRating"] == 3.0

        # Non-admin blocked from moderation (403); Faculty Coordinator scoped by department
        request(f"/admin/reviews/{rev3['id']}/moderate", 403, token=tok_industry1,
                body={"decision": "HIDE", "reason": "Self-hiding negative review attempt."})
        col_mech = request("/college/reviews", 200, token=tok_faculty1)[1]
        assert col_mech["page"]["totalElements"] == 1 and col_mech["page"]["items"][0]["id"] == rev1["id"]

        # Platform Admin hides rev3 -> excluded from summary (averageRating becomes 4.00, totalReviews=1),
        # student3 notified, student3 blocked from editing HIDDEN review (409), and original rating/comment preserved!
        mod_res = request(f"/admin/reviews/{rev3['id']}/moderate", 200, token=tok_admin,
                          body={"decision": "HIDE", "reason": "Confirmed scheduling dispute off-topic to curriculum."})[1]
        assert mod_res["moderationStatus"] == "HIDDEN" and mod_res["rating"] == 2
        assert request(f"/industries/{3}/rating-summary", 200, token=tok_student1)[1]["averageRating"] == 4.0
        assert request(f"/industries/{3}/rating-summary", 200, token=tok_student1)[1]["totalReviews"] == 1
        request(f"/student/reviews/{rev3['id']}", 409, token=tok_student3, method="PUT", body={
            "rating": 5, "comment": "Attempt edit after Platform Admin hid review.",
        })
        rev3_notifs = request("/notifications?type=REVIEW_MODERATION", 200, token=tok_student3)[1]["items"]
        assert len(rev3_notifs) == 1
        # Repeated moderation (HIDE -> PUBLISH -> REMOVE terminal) produces distinct notifications & enforces terminal immutability
        mod_pub = request(f"/admin/reviews/{rev3['id']}/moderate", 200, token=tok_admin,
                          body={"decision": "PUBLISH", "reason": "Restored after clarification verified."})[1]
        assert mod_pub["moderationStatus"] == "PUBLISHED"
        assert request(f"/industries/{3}/rating-summary", 200, token=tok_student1)[1]["totalReviews"] == 2
        request(f"/admin/reviews/{rev3['id']}/moderate", 200, token=tok_admin,
                body={"decision": "REMOVE", "reason": "Confirmed policy breach on final audit."})
        request(f"/admin/reviews/{rev3['id']}/moderate", 409, token=tok_admin,
                body={"decision": "PUBLISH", "reason": "Attempt restoring REMOVED terminal review."})
        assert len(request("/notifications?type=REVIEW_MODERATION", 200, token=tok_student3)[1]["items"]) == 3

        # Check 11/12: Cancelling an active booking stops new messaging sends (409) while preserving historical read access
        conv_unpaid = request("/college/messages/conversations", 201, token=tok_college1, body={
            "recipientUserId": industry1_id, "contextType": "BOOKING", "contextId": b_unpaid["id"],
            "subject": "Paid slot logistics", "initialMessage": "Confirming arrival timing.",
        })[1]
        request(f"/college/bookings/{b_unpaid['id']}/cancel", 200, token=tok_college1,
                body={"reason": "Post-verification cancellation test."})
        request(f"/messages/conversations/{conv_unpaid['id']}/messages", 409, token=tok_college1,
                body={"body": "Attempt send after cancellation."})
        assert request(f"/messages/conversations/{conv_unpaid['id']}/messages", 200, token=tok_college1)[1]["totalElements"] == 1
        print("Verified exposure reviews, concurrency lock, rating aggregates, privacy, and Admin moderation passed.", flush=True)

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
