"""Phase 6 isolated MySQL + Spring Boot verification for V12 Assessment & Feedback Management."""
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
WORK = ROOT / ".cache" / ("assessment-v12-test-" + secrets.token_hex(6))
PASSWORD = secrets.token_urlsafe(24)
SCHEMA = "assessment_v12_fixture"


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
                body = self._read_json()
                if self.path == "/v1/orders":
                    with outer.lock:
                        outer.seq += 1
                        oid = f"order_assess_{outer.seq:04d}"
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


def criteria_payload(scores):
    codes = [
        "TECHNICAL_UNDERSTANDING",
        "PRACTICAL_PERFORMANCE",
        "PROFESSIONAL_BEHAVIOUR",
        "COMMUNICATION",
        "SAFETY_AWARENESS",
        "PARTICIPATION_ENGAGEMENT",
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

        # 1. Start at V11 and establish bookings, payments, and attendance states
        app = start(11)
        wait_for(lambda: request("/health/db", 200), app)
        assert fixture_sql(
            "SELECT GROUP_CONCAT(version ORDER BY installed_rank) FROM flyway_schema_history WHERE success=1"
        ) == "1,2,3,4,5,6,7,8,9,10,11"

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
        mentor1_id = create_user("indmentor1@example.test", "Assigned Mentor", "INDUSTRY_MENTOR", 3)
        create_user("indmentor2@example.test", "Unassigned Mentor", "INDUSTRY_MENTOR", 3)

        tok_college1 = login("college1@example.test", "127.0.0.2")
        request(f"/verification/students/{student1_id}/approve", 204, token=tok_college1,
                body={"identityAndEmailVerified": True})
        fixture_sql(f"INSERT INTO college_student_profiles (student_user_id, college_id, department_id, roll_number) "
                    f"VALUES ({student1_id}, 1, 10, '22ME001') "
                    f"ON DUPLICATE KEY UPDATE department_id = 10, roll_number = '22ME001';")

        student2_id = create_user("student2@example.test", "Diya CheckedIn", "STUDENT", 1, dept_id=10, roll="22ME002")
        student3_id = create_user("student3@example.test", "Kabir PaidSettled", "STUDENT", 1, dept_id=11, roll="22CS003")
        student4_id = create_user("student4@example.test", "Meera Unpaid", "STUDENT", 1, dept_id=10, roll="22ME004")
        student5_id = create_user("student5@example.test", "Rohan Absent", "STUDENT", 1, dept_id=10, roll="22ME005")
        student_other_id = create_user("studentother@example.test", "Other Student", "STUDENT", 2, dept_id=12, roll="22EE001")

        tok_college2 = login("college2@example.test", "127.0.0.3")
        tok_faculty1 = login("faculty1@example.test", "127.0.0.4")
        tok_industry1 = login("industry1@example.test", "127.0.0.5")
        tok_industry2 = login("industry2@example.test", "127.0.0.6")
        tok_ind_sup = login("indsup@example.test", "127.0.0.7")
        tok_mentor1 = login("indmentor1@example.test", "127.0.0.8")
        tok_mentor2 = login("indmentor2@example.test", "127.0.0.9")
        tok_student1 = login("student1@example.test", "127.0.0.10")
        tok_student2 = login("student2@example.test", "127.0.0.11")
        tok_student3 = login("student3@example.test", "127.0.0.12")
        tok_student_other = login("studentother@example.test", "127.0.0.13")

        free_opp_id = request("/industry/opportunities", 201, token=tok_industry1, body={
            "title": "Free CNC Practical", "exposureType": "PRACTICAL_TRAINING",
            "description": "Free CNC practical workshop.", "deliveryMode": "ON_SITE",
            "location": "Plant 1", "pricingType": "FREE", "basePrice": 0, "currency": "INR", "status": "PUBLISHED",
        })[1]["id"]
        paid_opp_id = request("/industry/opportunities", 201, token=tok_industry1, body={
            "title": "Paid Robotics Lab", "exposureType": "LIVE_INDUSTRY_PROJECT",
            "description": "Paid hands-on robotics lab.", "deliveryMode": "ON_SITE",
            "location": "Robotics Wing", "pricingType": "PAID", "basePrice": 500, "currency": "INR", "status": "PUBLISHED",
        })[1]["id"]

        now = datetime.now(timezone.utc)
        free_sess_id = request(f"/industry/opportunities/{free_opp_id}/sessions", 201, token=tok_industry1, body={
            "title": "Free Morning Session", "startAt": (now + timedelta(days=1)).isoformat(),
            "endAt": (now + timedelta(days=1, hours=3)).isoformat(),
            "capacity": 10, "pricingType": "FREE", "price": 0, "currency": "INR", "state": "OPEN",
        })[1]["id"]
        paid_sess_id = request(f"/industry/opportunities/{paid_opp_id}/sessions", 201, token=tok_industry1, body={
            "title": "Paid Robotics Session", "startAt": (now + timedelta(days=2)).isoformat(),
            "endAt": (now + timedelta(days=2, hours=3)).isoformat(),
            "capacity": 10, "pricingType": "PAID", "price": 500, "currency": "INR", "state": "OPEN",
        })[1]["id"]

        # Bookings: FREE confirmed group (student1, student2, student5), PAID settled (student3), PAID unpaid (student4), Other college
        free_group = request("/college/bookings", 201, token=tok_college1, body={
            "opportunityId": free_opp_id, "sessionId": free_sess_id, "departmentId": 10,
            "participantCount": 3, "selectedStudentIds": [student1_id, student2_id, student5_id], "submitImmediately": True,
        })[1]
        request(f"/industry/bookings/{free_group['id']}/confirm", 200, token=tok_industry1, body={"remarks": "Confirmed free"})

        other_col_b = request("/college/bookings", 201, token=tok_college2, body={
            "opportunityId": free_opp_id, "sessionId": free_sess_id, "departmentId": 12,
            "participantCount": 1, "selectedStudentIds": [student_other_id], "submitImmediately": True,
        })[1]
        request(f"/industry/bookings/{other_col_b['id']}/confirm", 200, token=tok_industry1, body={"remarks": "Confirmed other"})

        paid_settled = request("/college/bookings", 201, token=tok_college1, body={
            "opportunityId": paid_opp_id, "sessionId": paid_sess_id, "departmentId": 11,
            "participantCount": 1, "selectedStudentIds": [student3_id], "submitImmediately": True,
        })[1]
        request(f"/industry/bookings/{paid_settled['id']}/confirm", 200, token=tok_industry1, body={"remarks": "Approved paid"})
        p_init = request(f"/college/bookings/{paid_settled['id']}/payments/initiate", 201, token=tok_college1, post=True)[1]
        razorpay_stub.register_captured("pay_v12_1", p_init["providerOrderId"], 50000, "INR")
        request(f"/college/payments/{p_init['id']}/verify", 200, token=tok_college1, body={
            "providerOrderId": p_init["providerOrderId"],
            "providerPaymentId": "pay_v12_1",
            "providerSignature": hmac_hex(f"{p_init['providerOrderId']}|pay_v12_1", key_secret),
        })

        paid_unpaid = request("/college/bookings", 201, token=tok_college1, body={
            "opportunityId": paid_opp_id, "sessionId": paid_sess_id, "departmentId": 10,
            "participantCount": 1, "selectedStudentIds": [student4_id], "submitImmediately": True,
        })[1]
        request(f"/industry/bookings/{paid_unpaid['id']}/confirm", 200, token=tok_industry1, body={"remarks": "Approved unpaid"})

        # Shift both sessions into attendance window and establish VERIFIED, CHECKED_IN, and ABSENT records cleanly
        fixture_sql(f"UPDATE exposure_sessions SET start_at = UTC_TIMESTAMP() - INTERVAL 40 MINUTE, "
                    f"end_at = UTC_TIMESTAMP() + INTERVAL 60 MINUTE WHERE id IN ({free_sess_id}, {paid_sess_id})")
        request(f"/industry/sessions/{free_sess_id}/attendance/window/open", 200, token=tok_ind_sup, post=True)
        sess_qr = request(f"/industry/sessions/{free_sess_id}/attendance/qr", 201, token=tok_ind_sup, post=True)[1]["token"]
        request("/student/attendance/qr-submit", 200, token=tok_student1, body={"token": sess_qr, "action": "CHECK_IN"})
        request("/student/attendance/qr-submit", 200, token=tok_student1, body={"token": sess_qr, "action": "CHECK_OUT"})
        request("/student/attendance/qr-submit", 200, token=tok_student2, body={"token": sess_qr, "action": "CHECK_IN"})
        request("/student/attendance/qr-submit", 200, token=tok_student_other, body={"token": sess_qr, "action": "CHECK_IN"})
        request("/student/attendance/qr-submit", 200, token=tok_student_other, body={"token": sess_qr, "action": "CHECK_OUT"})

        fixture_sql(f"UPDATE exposure_sessions SET end_at = UTC_TIMESTAMP() - INTERVAL 5 MINUTE WHERE id = {free_sess_id}")
        request(f"/industry/sessions/{free_sess_id}/attendance/window/close", 200, token=tok_ind_sup, post=True)
        request(f"/industry/sessions/{free_sess_id}/attendance/finalize", 200, token=tok_industry1, post=True)

        # Open paid session window & mark student3 VERIFIED manually WITHOUT finalizing window yet
        request(f"/industry/sessions/{paid_sess_id}/attendance/window/open", 200, token=tok_ind_sup, post=True)
        paid_roster = request(f"/industry/sessions/{paid_sess_id}/attendance", 200, token=tok_ind_sup)[1]["roster"]["items"]
        s3_pid = next(i["id"] for i in paid_roster if i["studentUserId"] == student3_id)
        request(f"/industry/attendance/{s3_pid}/manual", 200, token=tok_ind_sup,
                body={"targetStatus": "VERIFIED", "reason": "Manually verified before finalization check."})

        # Look up free session participant IDs for tests
        free_roster = request(f"/industry/sessions/{free_sess_id}/attendance", 200, token=tok_ind_sup)[1]["roster"]["items"]
        s1_pid = next(i["id"] for i in free_roster if i["studentUserId"] == student1_id)
        s2_pid = next(i["id"] for i in free_roster if i["studentUserId"] == student2_id)
        s5_pid = next(i["id"] for i in free_roster if i["studentUserId"] == student5_id)
        s4_pid = int(fixture_sql(f"SELECT id FROM booking_participants WHERE booking_id={paid_unpaid['id']}"))

        # 2. Backup V11 -> restore -> verify V12 migration & full V11 content preservation
        content_query = (
            "SELECT id, email_normalized, status FROM users ORDER BY id; "
            "SELECT id, booking_reference, participant_count, booking_status, payment_status FROM bookings ORDER BY id; "
            "SELECT id, booking_id, student_user_id, is_active FROM booking_participants ORDER BY id; "
            "SELECT id, booking_participant_id, status FROM attendance_records ORDER BY id; "
            "SELECT id, payment_reference, booking_id, amount_minor, status FROM payment_transactions ORDER BY id; "
            "SELECT id, opportunity_id, booked_count, state FROM exposure_sessions ORDER BY id;"
        )
        v11_before = fixture_sql(content_query)
        stop(app)
        app = None

        backup = WORK / "pre-v12.sql"
        local_mysql = ["--no-defaults", "--protocol=TCP", "-h127.0.0.1", f"-P{db_port}", "-uroot"]
        subprocess.run([MYSQL / "mysqldump.exe", *local_mysql, "--single-transaction", "--quick",
                        "--no-tablespaces", "--set-gtid-purged=OFF", "--triggers",
                        f"--result-file={backup}", SCHEMA], check=True, timeout=30)
        assert backup.stat().st_size > 0
        restore = SCHEMA + "_v12_restore"
        sql(db_port, f"CREATE DATABASE {restore}")
        with backup.open("rb") as dump:
            subprocess.run([MYSQL / "mysql.exe", *local_mysql, restore], stdin=dump, check=True, timeout=30)
        assert sql(db_port, f"USE {restore}; {content_query}") == v11_before
        assert sql(db_port, f"USE {restore}; SELECT MAX(CAST(version AS UNSIGNED)) FROM flyway_schema_history WHERE success=1") == "11"
        print("Disposable V11 backup and restore content comparison passed.", flush=True)

        app = start(12)
        wait_for(lambda: request("/health/db", 200), app)
        assert fixture_sql(
            "SELECT GROUP_CONCAT(version ORDER BY installed_rank) FROM flyway_schema_history WHERE success=1"
        ) == "1,2,3,4,5,6,7,8,9,10,11,12"
        assert fixture_sql(content_query) == v11_before
        print("V12 migration and V11 record-content preservation passed.", flush=True)

        # 3. Mentor Assignment & Attendance/Payment Eligibility Guards
        # Unassigned mentor sees 0 candidates and cannot create assessments
        assert request("/industry/assessments/candidates", 200, token=tok_mentor2)[1]["total"] == 0
        request("/industry/assessments", 403, token=tok_mentor2, body={"bookingParticipantId": s1_pid})
        request(f"/industry/sessions/{free_sess_id}/mentors", 403, token=tok_mentor2, body={"mentorUserId": mentor1_id})

        # Admin/Supervisor assigns mentor1 to free_sess_id
        request(f"/industry/sessions/{free_sess_id}/mentors", 201, token=tok_ind_sup, body={"mentorUserId": mentor1_id})
        cands = request(f"/industry/sessions/{free_sess_id}/assessments/candidates", 200, token=tok_mentor1)[1]["items"]
        assert any(c["studentUserId"] == student1_id and c["eligibleForDraft"] is True for c in cands)
        assert any(c["studentUserId"] == student2_id and c["eligibleForDraft"] is False for c in cands)

        # Reject CHECKED_IN (s2), ABSENT (s5), and unpaid APPROVED (s4)
        for bad_pid in (s2_pid, s5_pid, s4_pid):
            request("/industry/assessments", 409, token=tok_industry1, body={
                "bookingParticipantId": bad_pid,
                "criterionScores": criteria_payload([4, 4, 4, 4, 4, 4]),
                "skillRatings": [{"skillName": "Technical Execution", "rating": 4}],
                "mentorFeedback": "Ineligible participant test.",
            })
        print("Mentor assignment enforcement and attendance/payment eligibility rejections passed.", flush=True)

        # 4. Score Validation, Concurrent Creation, Server Calculation & Draft Visibility
        request("/industry/assessments", 400, token=tok_mentor1, body={
            "bookingParticipantId": s1_pid,
            "criterionScores": criteria_payload([6, 4, 4, 4, 4, 4]),
            "skillRatings": [{"skillName": "Technical Execution", "rating": 5}],
            "mentorFeedback": "Out-of-range score test.",
        })

        body_v1 = {
            "bookingParticipantId": s1_pid,
            "criterionScores": criteria_payload([5, 5, 4, 4, 5, 4]),
            "skillRatings": [
                {"skillCode": "INDUSTRIAL_SAFETY", "skillName": "Industrial Safety Compliance", "rating": 5, "comment": "Exemplary PPE discipline"},
                {"skillName": "CNC Tooling Setup", "category": "Machining", "rating": 4, "comment": "Accurate zeroing"},
            ],
            "mentorFeedback": "Strong practical grasp and strict adherence to shop floor safety.",
            "improvementRecommendations": "Include tolerance tolerances on setup sheets.",
            "internalNotes": "Industry internal calibration note: top 10% batch.",
        }

        def concurrent_create(_):
            return api(app_port, "/industry/assessments", (201, 409), token=tok_mentor1, body=body_v1)

        with concurrent.futures.ThreadPoolExecutor(max_workers=2) as pool:
            res_create = list(pool.map(concurrent_create, range(2)))
        assert sum(1 for st, _, _ in res_create if st == 201) == 1
        assert sum(1 for st, _, _ in res_create if st == 409) == 1
        created_v1 = next(d for st, d, _ in res_create if st == 201)
        v1_id = created_v1["id"]
        assert created_v1["status"] == "DRAFT"
        assert created_v1["totalScore"] == 27 and float(created_v1["overallScore"]) == 4.50
        assert float(created_v1["overallPercentage"]) == 90.00 and created_v1["grade"] == "EXCELLENT"

        # Student and College CANNOT access unpublished DRAFT
        assert request("/student/assessments", 200, token=tok_student1)[1]["total"] == 0
        request(f"/student/assessments/{v1_id}", 404, token=tok_student1)
        request(f"/college/assessments/{v1_id}", 404, token=tok_college1)
        print("Score validation, concurrency lock, server calculation, and draft invisibility passed.", flush=True)

        # 5. Submission -> College Return -> Revision v2 -> College Approve -> Role-Gated Publish -> Immutability
        submitted_v1 = request(f"/industry/assessments/{v1_id}/submit", 200, token=tok_mentor1, post=True)[1]
        assert submitted_v1["status"] == "SUBMITTED"
        # Cannot publish directly without College approval
        request(f"/industry/assessments/{v1_id}/publish", 409, token=tok_industry1, post=True)
        # Cannot edit after submission
        request(f"/industry/assessments/{v1_id}", 409, token=tok_mentor1, method="PUT", body={
            "mentorFeedback": "Attempting edit while submitted",
        })

        # College access & internal notes redaction; Faculty Mech sees Mech student1 cleanly
        col_view = request(f"/college/assessments/{v1_id}", 200, token=tok_faculty1)[1]
        assert "internalNotes" not in col_view
        request(f"/college/assessments/{v1_id}", 404, token=tok_college2)
        request(f"/industry/assessments/{v1_id}", 404, token=tok_industry2)

        # Faculty returns v1 for richer evidence -> scores remain intact, RETURNED state
        returned_v1 = request(f"/college/assessments/{v1_id}/review", 200, token=tok_faculty1, body={
            "decision": "RETURNED",
            "rationale": "Please add safety check observation detail to feedback.",
        })[1]
        assert returned_v1["status"] == "RETURNED"
        request(f"/industry/assessments/{v1_id}", 409, token=tok_mentor1, method="PUT", body={"mentorFeedback": "No direct edit on returned"})

        # Concurrent 2-thread revision on RETURNED v1 -> 1x201, 1x409; updates draft, submits v2
        def concurrent_revise(_):
            return api(app_port, f"/industry/assessments/{v1_id}/revise", (201, 409), token=tok_mentor1, post=True)

        with concurrent.futures.ThreadPoolExecutor(max_workers=2) as pool:
            res_rev = list(pool.map(concurrent_revise, range(2)))
        assert sum(1 for st, _, _ in res_rev if st == 201) == 1
        assert sum(1 for st, _, _ in res_rev if st == 409) == 1
        revised_v2 = next(d for st, d, _ in res_rev if st == 201)
        v2_id = revised_v2["id"]
        assert revised_v2["version"] == 2 and revised_v2["previousVersionId"] == v1_id and revised_v2["status"] == "DRAFT"
        # Old non-current version cannot be published or re-reviewed
        request(f"/industry/assessments/{v1_id}/publish", 409, token=tok_industry1, post=True)
        request(f"/college/assessments/{v1_id}/review", 409, token=tok_faculty1,
                body={"decision": "APPROVED", "rationale": "Cannot review old version"})

        updated_v2 = request(f"/industry/assessments/{v2_id}", 200, token=tok_mentor1, method="PUT", body={
            "criterionScores": criteria_payload([5, 5, 5, 5, 5, 4]),
            "skillRatings": [
                {"skillCode": "INDUSTRIAL_SAFETY", "skillName": "Industrial Safety Compliance", "rating": 5},
                {"skillName": "CNC Tooling Setup", "category": "Machining", "rating": 5},
            ],
            "mentorFeedback": "Demonstrated comprehensive CNC setup and lockout-tagout safety verification.",
            "improvementRecommendations": "Ready for supervised independent shift tasks.",
            "internalNotes": "Updated per faculty feedback.",
        })[1]
        assert updated_v2["totalScore"] == 29 and float(updated_v2["overallScore"]) == 4.83 and updated_v2["grade"] == "EXCELLENT"

        request(f"/industry/assessments/{v2_id}/submit", 200, token=tok_mentor1, post=True)
        approved_v2 = request(f"/college/assessments/{v2_id}/review", 200, token=tok_faculty1, body={
            "decision": "APPROVED",
            "rationale": "Verified mechanical skill rubric and feedback completeness.",
        })[1]
        assert approved_v2["status"] == "APPROVED"
        # Duplicate college review rejected (409)
        request(f"/college/assessments/{v2_id}/review", 409, token=tok_faculty1, body={
            "decision": "APPROVED", "rationale": "Duplicate review check.",
        })

        # Student still cannot view APPROVED until INDUSTRY_ADMIN publishes
        request(f"/student/assessments/{v2_id}", 404, token=tok_student1)
        request(f"/industry/assessments/{v2_id}/publish", 403, token=tok_mentor1, post=True)
        request(f"/industry/assessments/{v2_id}/publish", 403, token=tok_ind_sup, post=True)

        published_v2 = request(f"/industry/assessments/{v2_id}/publish", 200, token=tok_industry1, body={
            "reason": "Published verified cohort assessment.",
        })[1]
        assert published_v2["status"] == "PUBLISHED" and published_v2["resultsPublished"] is True
        assert [e["eventType"] for e in published_v2["auditHistory"]] == [
            "REVISION_CREATED", "DRAFT_UPDATED", "SUBMITTED", "COLLEGE_APPROVED", "PUBLISHED"
        ]
        # Duplicate publish / edit rejected cleanly
        request(f"/industry/assessments/{v2_id}/publish", 409, token=tok_industry1, post=True)
        request(f"/industry/assessments/{v2_id}", 409, token=tok_industry1, method="PUT", body={"mentorFeedback": "Post-publish tamper"})

        # Student views published result & verified skills; student2 gets 404
        stu_list = request("/student/assessments", 200, token=tok_student1)[1]["items"]
        assert len(stu_list) == 1 and stu_list[0]["id"] == v2_id and stu_list[0]["eligibleForCredentialEvidence"] is True
        stu_detail = request(f"/student/assessments/{v2_id}", 200, token=tok_student1)[1]
        assert "internalNotes" not in stu_detail and stu_detail["totalScore"] == 29
        stu_skills = request("/student/skills", 200, token=tok_student1)[1]
        assert len(stu_skills) == 2 and any(s["skillName"] == "CNC Tooling Setup" and s["rating"] == 5 for s in stu_skills)
        request(f"/student/assessments/{v2_id}", 404, token=tok_student2)
        print("Submission, college review, v2 revision, admin publish, immutability, and student privacy passed.", flush=True)

        # 6. Paid Settled Assessment Blocked From Publishing Until Attendance Finalized + Consistency Check
        paid_draft = request("/industry/assessments", 201, token=tok_industry1, body={
            "bookingParticipantId": s3_pid,
            "criterionScores": criteria_payload([4, 4, 4, 4, 4, 4]),
            "skillRatings": [{"skillName": "Workplace Communication & Collaboration", "rating": 4}],
            "mentorFeedback": "Completed robotics lab modules safely and on schedule.",
        })[1]
        request(f"/industry/assessments/{paid_draft['id']}/submit", 200, token=tok_industry1, post=True)
        # Faculty1 (Mech dept 10) CANNOT access or review CSE student3 (dept 11) -> 404; College1 CAN!
        request(f"/college/assessments/{paid_draft['id']}", 404, token=tok_faculty1)
        request(f"/college/assessments/{paid_draft['id']}/review", 200, token=tok_college1, body={
            "decision": "APPROVED", "rationale": "Verified CSE robotics evaluation.",
        })
        # Publish blocked with 409 while paid_sess_id attendance window is still OPEN (not FINALIZED)
        request(f"/industry/assessments/{paid_draft['id']}/publish", 409, token=tok_industry1, post=True)

        # Resolve unpaid booking, finalize paid session attendance, and publish cleanly
        request(f"/college/bookings/{paid_unpaid['id']}/cancel", 200, token=tok_college1, body={"reason": "Unpaid slot released"})
        fixture_sql(f"UPDATE exposure_sessions SET end_at = UTC_TIMESTAMP() - INTERVAL 5 MINUTE WHERE id = {paid_sess_id}")
        request(f"/industry/sessions/{paid_sess_id}/attendance/window/close", 200, token=tok_ind_sup, post=True)
        request(f"/industry/sessions/{paid_sess_id}/attendance/finalize", 200, token=tok_industry1, post=True)
        paid_pub = request(f"/industry/assessments/{paid_draft['id']}/publish", 200, token=tok_industry1, post=True)[1]
        assert paid_pub["status"] == "PUBLISHED" and paid_pub["resultsPublished"] is True

        # Confirm free session booked_count and payment settlement records remain untouched by assessments
        assert fixture_sql(f"SELECT booked_count FROM exposure_sessions WHERE id={free_sess_id}") == "4"
        assert fixture_sql(f"SELECT status FROM payment_transactions WHERE booking_id={paid_settled['id']}") == "SUCCEEDED"

        # Removing mentor assignment immediately revokes mentor access (403)
        request(f"/industry/sessions/{free_sess_id}/mentors/{mentor1_id}", 204, token=tok_ind_sup, method="DELETE")
        request(f"/industry/assessments/{v2_id}", 403, token=tok_mentor1)
        request(f"/industry/sessions/{free_sess_id}/assessments/candidates", 403, token=tok_mentor1)

        # College REJECTED decision is terminal (v1_other cannot be edited, revised, or published)
        s_other_pid = next(i["id"] for i in free_roster if i["studentUserId"] == student_other_id)
        rej_draft = request("/industry/assessments", 201, token=tok_industry1, body={
            "bookingParticipantId": s_other_pid,
            "criterionScores": criteria_payload([3, 3, 3, 3, 3, 3]),
            "skillRatings": [{"skillName": "Technical Execution", "rating": 3}],
            "mentorFeedback": "Evaluation submitted for rejection test.",
        })[1]
        request(f"/industry/assessments/{rej_draft['id']}/submit", 200, token=tok_industry1, post=True)
        rej_res = request(f"/college/assessments/{rej_draft['id']}/review", 200, token=tok_college2, body={
            "decision": "REJECTED", "rationale": "Insufficient evidence of task mastery.",
        })[1]
        assert rej_res["status"] == "REJECTED"
        request(f"/industry/assessments/{rej_draft['id']}/revise", 409, token=tok_industry1, post=True)
        request(f"/industry/assessments/{rej_draft['id']}/publish", 409, token=tok_industry1, post=True)
        request(f"/industry/assessments/{rej_draft['id']}", 409, token=tok_industry1, method="PUT",
                body={"mentorFeedback": "Post-rejection edit attempt"})
        assert request("/student/assessments", 200, token=tok_student_other)[1]["total"] == 0
        print("Unfinalized attendance block, department isolation, paid publication, mentor removal, rejection immutability, and data consistency passed.", flush=True)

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
