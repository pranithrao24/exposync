"""Phase 7 isolated MySQL + Spring Boot verification for V13 Exposure Passports & Certificates."""
import argparse
import base64
import concurrent.futures
from datetime import datetime, timedelta, timezone
import hashlib
import hmac
import http.client
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import io
import json
import os
from pathlib import Path
import re
import secrets
import shutil
import socket
import subprocess
import threading
import time
import zlib

from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
MYSQL = Path(os.environ.get("EXPOSYNC_TEST_MYSQL_BIN", r"C:\Program Files\MySQL\MySQL Server 8.0\bin"))
WORK = ROOT / ".cache" / ("credential-v13-test-" + secrets.token_hex(6))
PASSWORD = secrets.token_urlsafe(24)
SCHEMA = "credential_v13_fixture"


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


# Independent ISO/IEC 18004 pixel QR decoder (Level M, Byte Mode, format BCH + GF(256) RS verification)
def _gf_mul(x, y):
    z = 0
    for i in range(7, -1, -1):
        z = (z << 1) ^ ((z >> 7) * 0x11D)
        z ^= ((y >> i) & 1) * x
    return z


def _gf_pow(base, exp):
    res = 1
    for _ in range(exp):
        res = _gf_mul(res, base)
    return res


def decode_qr_image(img: Image.Image) -> str:
    gray = img.convert("L")
    w, h = gray.size
    px = gray.load()

    min_x, min_y, max_x, max_y = w, h, -1, -1
    for y in range(h):
        for x in range(w):
            if px[x, y] < 128:
                if x < min_x:
                    min_x = x
                if y < min_y:
                    min_y = y
                if x > max_x:
                    max_x = x
                if y > max_y:
                    max_y = y
    assert max_x > min_x and max_y > min_y
    box_w = max_x - min_x + 1
    box_h = max_y - min_y + 1
    assert abs(box_w - box_h) <= max(4, int(box_w * 0.04))

    finder_px = 0
    while min_x + finder_px <= max_x and px[min_x + finder_px, min_y + 1] < 128:
        finder_px += 1
    assert finder_px >= 7
    mod_px = finder_px / 7.0
    raw_size = round(box_w / mod_px)
    version = max(1, min(10, round((raw_size - 17) / 4)))
    size = 17 + 4 * version
    grid = [[px[min(w - 1, int(min_x + (c + 0.5) * box_w / size)),
                min(h - 1, int(min_y + (r + 0.5) * box_h / size))] < 128
             for c in range(size)] for r in range(size)]

    fmt1 = 0
    for i in range(14, 8, -1):
        fmt1 = (fmt1 << 1) | int(grid[8][14 - i])
    for val in (grid[8][7], grid[8][8], grid[7][8]):
        fmt1 = (fmt1 << 1) | int(val)
    for i in range(5, -1, -1):
        fmt1 = (fmt1 << 1) | int(grid[i][8])

    fmt2 = 0
    for i in range(14, 7, -1):
        fmt2 = (fmt2 << 1) | int(grid[size - 15 + i][8])
    for i in range(7, -1, -1):
        fmt2 = (fmt2 << 1) | int(grid[8][size - 1 - i])
    assert fmt1 == fmt2, (fmt1, fmt2)

    unmasked_fmt = fmt1 ^ 0x5412
    rem = unmasked_fmt
    for b in range(14, 9, -1):
        if (rem >> b) & 1:
            rem ^= (0x537 << (b - 10))
    assert rem == 0
    assert ((unmasked_fmt >> 13) & 0x3) == 0
    mask = (unmasked_fmt >> 10) & 0x7

    version = (size - 17) // 4
    reserved = [[False] * size for _ in range(size)]
    for r in range(9):
        for c in range(9):
            reserved[r][c] = True
    for r in range(9):
        for c in range(size - 8, size):
            reserved[r][c] = True
    for r in range(size - 8, size):
        for c in range(9):
            reserved[r][c] = True
    for i in range(8, size - 8):
        reserved[6][i] = True
        reserved[i][6] = True
    centers_map = {
        1: (), 2: (6, 18), 3: (6, 22), 4: (6, 26), 5: (6, 30),
        6: (6, 34), 7: (6, 22, 38), 8: (6, 24, 42), 9: (6, 26, 46), 10: (6, 28, 50),
    }
    for r in centers_map[version]:
        for c in centers_map[version]:
            if (r <= 8 and c <= 8) or (r <= 8 and c >= size - 9) or (r >= size - 9 and c <= 8):
                continue
            for dr in range(-2, 3):
                for dc in range(-2, 3):
                    reserved[r + dr][c + dc] = True
    if version >= 7:
        for r in range(6):
            for c in range(3):
                reserved[r][size - 11 + c] = True
                reserved[size - 11 + c][r] = True

    specs = {
        1: (26, 10, 1, 16, 0, 0), 2: (44, 16, 1, 28, 0, 0), 3: (70, 26, 1, 44, 0, 0),
        4: (100, 18, 2, 32, 0, 0), 5: (134, 24, 2, 43, 0, 0), 6: (172, 16, 4, 27, 0, 0),
        7: (196, 18, 4, 31, 0, 0), 8: (242, 22, 2, 38, 2, 39), 9: (292, 22, 3, 36, 2, 37),
        10: (346, 26, 4, 43, 1, 44),
    }
    total_cw, ec_per, g1_b, g1_d, g2_b, g2_d = specs[version]

    mask_fns = [
        lambda r, c: (r + c) % 2 == 0,
        lambda r, c: r % 2 == 0,
        lambda r, c: c % 3 == 0,
        lambda r, c: (r + c) % 3 == 0,
        lambda r, c: (r // 2 + c // 3) % 2 == 0,
        lambda r, c: ((r * c) % 2 + (r * c) % 3) == 0,
        lambda r, c: (((r * c) % 2 + (r * c) % 3) % 2) == 0,
        lambda r, c: (((r + c) % 2 + (r * c) % 3) % 2) == 0,
    ]
    raw_bits = []
    upward = True
    right_col = size - 1
    while right_col >= 1:
        if right_col == 6:
            right_col = 5
        for step in range(size):
            r = (size - 1 - step) if upward else step
            for dx in (0, 1):
                c = right_col - dx
                if not reserved[r][c]:
                    raw_bits.append(int(grid[r][c] ^ mask_fns[mask](r, c)))
        upward = not upward
        right_col -= 2

    all_cw = bytearray(total_cw)
    for i in range(total_cw * 8):
        all_cw[i >> 3] = (all_cw[i >> 3] << 1) | raw_bits[i]

    num_blocks = g1_b + g2_b
    d_blocks = [bytearray(g1_d if b < g1_b else g2_d) for b in range(num_blocks)]
    e_blocks = [bytearray(ec_per) for _ in range(num_blocks)]
    pos = 0
    for col in range(max(g1_d, g2_d)):
        for b in range(num_blocks):
            if col < len(d_blocks[b]):
                d_blocks[b][col] = all_cw[pos]
                pos += 1
    for col in range(ec_per):
        for b in range(num_blocks):
            e_blocks[b][col] = all_cw[pos]
            pos += 1

    for b in range(num_blocks):
        full = d_blocks[b] + e_blocks[b]
        for j in range(ec_per):
            root = _gf_pow(2, j)
            eval_val = 0
            for sym in full:
                eval_val = _gf_mul(eval_val, root) ^ sym
            assert eval_val == 0, "RS ECC syndrome non-zero!"

    stream = b"".join(bytes(b) for b in d_blocks)
    mode = (stream[0] >> 4) & 0xF
    assert mode == 4
    if version >= 10:
        length = ((stream[0] & 0xF) << 12) | (stream[1] << 4) | ((stream[2] >> 4) & 0xF)
        start_idx = 2
    else:
        length = ((stream[0] & 0xF) << 4) | ((stream[1] >> 4) & 0xF)
        start_idx = 1
    decoded = bytes(((stream[start_idx + i] & 0xF) << 4) | ((stream[start_idx + i + 1] >> 4) & 0xF) for i in range(length))
    return decoded.decode("utf-8")


def decode_qr_data_url(data_url: str) -> str:
    assert data_url.startswith("data:image/png;base64,")
    png_bytes = base64.b64decode(data_url.split(",", 1)[1])
    return decode_qr_image(Image.open(io.BytesIO(png_bytes)))


def inspect_pdf_with_pdfbox(pdf_bytes: bytes, java_exe: Path) -> tuple[int, float, float, str, Image.Image]:
    """Parse PDF structure, extract Unicode text via PDFBox, and render page 0 at 300 DPI for QR verification."""
    assert pdf_bytes.startswith(b"%PDF-")
    repo = ROOT / ".cache" / "maven" / "repository"
    jars = [
        repo / "org/apache/pdfbox/pdfbox/3.0.8/pdfbox-3.0.8.jar",
        repo / "org/apache/pdfbox/pdfbox-io/3.0.8/pdfbox-io-3.0.8.jar",
        repo / "org/apache/pdfbox/fontbox/3.0.8/fontbox-3.0.8.jar",
        sorted((repo / "commons-logging/commons-logging").glob("*/*.jar"))[-1],
    ]
    cp = os.pathsep.join(str(j) for j in jars)
    helper = WORK / "PdfInspector.java"
    if not helper.exists():
        helper.write_text(
            "import org.apache.pdfbox.Loader;\n"
            "import org.apache.pdfbox.pdmodel.PDDocument;\n"
            "import org.apache.pdfbox.pdmodel.common.PDRectangle;\n"
            "import org.apache.pdfbox.rendering.PDFRenderer;\n"
            "import org.apache.pdfbox.text.PDFTextStripper;\n"
            "import javax.imageio.ImageIO;\n"
            "import java.awt.image.BufferedImage;\n"
            "import java.io.File;\n"
            "import java.nio.charset.StandardCharsets;\n"
            "import java.nio.file.Files;\n"
            "public class PdfInspector {\n"
            "  public static void main(String[] args) throws Exception {\n"
            "    try (PDDocument doc = Loader.loadPDF(new File(args[0]))) {\n"
            "      PDRectangle box = doc.getPage(0).getMediaBox();\n"
            "      String text = new PDFTextStripper().getText(doc);\n"
            "      Files.writeString(new File(args[1]).toPath(), text, StandardCharsets.UTF_8);\n"
            "      BufferedImage img = new PDFRenderer(doc).renderImageWithDPI(0, 300f);\n"
            "      ImageIO.write(img, \"PNG\", new File(args[2]));\n"
            "      System.out.println(doc.getNumberOfPages() + \"|\" + box.getWidth() + \"|\" + box.getHeight());\n"
            "    }\n"
            "  }\n"
            "}\n",
            encoding="utf-8",
        )
    pdf_file = WORK / "inspect_target.pdf"
    txt_file = WORK / "inspect_text.txt"
    png_file = WORK / "inspect_page.png"
    pdf_file.write_bytes(pdf_bytes)
    res = subprocess.run([java_exe, "-cp", cp, str(helper), str(pdf_file), str(txt_file), str(png_file)],
                         capture_output=True, text=True, check=True, timeout=30)
    pages_s, w_s, h_s = res.stdout.strip().splitlines()[-1].split("|")
    text = txt_file.read_text(encoding="utf-8")
    rendered = Image.open(png_file).copy()
    return int(pages_s), float(w_s), float(h_s), text, rendered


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
                        oid = f"order_cert_{outer.seq:04d}"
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
    parser = argparse.ArgumentParser(description="Verify Phase 7 V13 Exposure Passports & Certificates.")
    parser.add_argument("--save-sample-pdf", default="", help="Optional path to save the generated sample PDF certificate.")
    args = parser.parse_args()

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

        # 1. Start at V12 and establish bookings, payments, finalized attendance & published assessments
        app = start(12)
        wait_for(lambda: request("/health/db", 200), app)
        assert fixture_sql(
            "SELECT GROUP_CONCAT(version ORDER BY installed_rank) FROM flyway_schema_history WHERE success=1"
        ) == "1,2,3,4,5,6,7,8,9,10,11,12"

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

        student2_id = create_user("student2@example.test", "Diya Incomplete", "STUDENT", 1, dept_id=10, roll="22ME002")
        student3_id = create_user("student3@example.test", "Kabir PaidSettled", "STUDENT", 1, dept_id=11, roll="22CS003")
        student4_id = create_user("student4@example.test", "Meera Unpaid", "STUDENT", 1, dept_id=10, roll="22ME004")
        student5_id = create_user("student5@example.test", "Rohan Unpublished", "STUDENT", 1, dept_id=10, roll="22ME005")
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
        tok_student4 = login("student4@example.test", "127.0.0.13")
        tok_student5 = login("student5@example.test", "127.0.0.14")
        tok_student_other = login("studentother@example.test", "127.0.0.15")

        free_opp_id = request("/industry/opportunities", 201, token=tok_industry1, body={
            "title": "Free CNC Practical", "exposureType": "PRACTICAL_TRAINING",
            "description": "Free CNC practical workshop.", "deliveryMode": "ON_SITE",
            "location": "Plant 1", "pricingType": "FREE", "basePrice": 0, "currency": "INR", "status": "PUBLISHED",
        })[1]["id"]
        paid_opp_id = request("/industry/opportunities", 201, token=tok_industry1, body={
            "title": "Paid Robotics Lab", "exposureType": "LIVE_INDUSTRY_PROJECT",
            "description": "Paid robotics capstone.", "deliveryMode": "ON_SITE",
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

        # Bookings & settlement
        free_group = request("/college/bookings", 201, token=tok_college1, body={
            "opportunityId": free_opp_id, "sessionId": free_sess_id, "departmentId": 10,
            "participantCount": 3, "selectedStudentIds": [student1_id, student2_id, student5_id], "submitImmediately": True,
        })[1]
        request(f"/industry/bookings/{free_group['id']}/confirm", 200, token=tok_industry1, body={"remarks": "Confirmed free"})

        other_col_b = request("/college/bookings", 201, token=tok_college2, body={
            "opportunityId": free_opp_id, "sessionId": free_sess_id, "departmentId": 12,
            "participantCount": 1, "selectedStudentIds": [student_other_id], "submitImmediately": True,
        })[1]
        request(f"/industry/bookings/{other_col_b['id']}/confirm", 200, token=tok_industry1, body={"remarks": "Other confirmed"})

        paid_settled = request("/college/bookings", 201, token=tok_college1, body={
            "opportunityId": paid_opp_id, "sessionId": paid_sess_id, "departmentId": 11,
            "participantCount": 1, "selectedStudentIds": [student3_id], "submitImmediately": True,
        })[1]
        request(f"/industry/bookings/{paid_settled['id']}/confirm", 200, token=tok_industry1, body={"remarks": "Paid confirmed"})
        p_init = request(f"/college/bookings/{paid_settled['id']}/payments/initiate", 201, token=tok_college1, post=True)[1]
        razorpay_stub.register_captured("pay_v13_1", p_init["providerOrderId"], 50000, "INR")
        request(f"/college/payments/{p_init['id']}/verify", 200, token=tok_college1, body={
            "providerOrderId": p_init["providerOrderId"],
            "providerPaymentId": "pay_v13_1",
            "providerSignature": hmac_hex(f"{p_init['providerOrderId']}|pay_v13_1", key_secret),
        })

        paid_unpaid = request("/college/bookings", 201, token=tok_college1, body={
            "opportunityId": paid_opp_id, "sessionId": paid_sess_id, "departmentId": 10,
            "participantCount": 1, "selectedStudentIds": [student4_id], "submitImmediately": True,
        })[1]
        request(f"/industry/bookings/{paid_unpaid['id']}/confirm", 200, token=tok_industry1, body={"remarks": "Paid unpaid"})

        # Attendance + Finalization on both sessions (release unpaid student4 first? No, keep unpaid student4 APPROVED on separate or cancel?
        # Keep student4 APPROVED? Wait: Phase 5 blocks finalize on session with APPROVED booking, so put unpaid student4 on an extra paid session!)
        paid_unpaid_sess_id = request(f"/industry/opportunities/{paid_opp_id}/sessions", 201, token=tok_industry1, body={
            "title": "Paid Unsettled Session", "startAt": (now + timedelta(days=3)).isoformat(),
            "endAt": (now + timedelta(days=3, hours=2)).isoformat(),
            "capacity": 5, "pricingType": "PAID", "price": 500, "currency": "INR", "state": "OPEN",
        })[1]["id"]
        # Cancel unpaid booking in paid_sess_id, create unpaid in paid_unpaid_sess_id
        request(f"/college/bookings/{paid_unpaid['id']}/cancel", 200, token=tok_college1, body={"reason": "Moved"})
        paid_unpaid = request("/college/bookings", 201, token=tok_college1, body={
            "opportunityId": paid_opp_id, "sessionId": paid_unpaid_sess_id, "departmentId": 10,
            "participantCount": 1, "selectedStudentIds": [student4_id], "submitImmediately": True,
        })[1]
        request(f"/industry/bookings/{paid_unpaid['id']}/confirm", 200, token=tok_industry1, body={"remarks": "Unsettled slot"})

        fixture_sql(f"UPDATE exposure_sessions SET start_at = UTC_TIMESTAMP() - INTERVAL 45 MINUTE, "
                    f"end_at = UTC_TIMESTAMP() + INTERVAL 135 MINUTE WHERE id IN ({free_sess_id}, {paid_sess_id})")
        request(f"/industry/sessions/{free_sess_id}/attendance/window/open", 200, token=tok_ind_sup, post=True)
        qr_free = request(f"/industry/sessions/{free_sess_id}/attendance/qr", 201, token=tok_ind_sup, post=True)[1]["token"]
        for tok_stu in (tok_student1, tok_student2, tok_student5, tok_student_other):
            request("/student/attendance/qr-submit", 200, token=tok_stu, body={"token": qr_free, "action": "CHECK_IN"})
        # Deliberately keep check_in vs check_out interval > 0 and <= scheduled
        fixture_sql(f"UPDATE attendance_records SET check_in_at = UTC_TIMESTAMP(6) - INTERVAL 35 MINUTE WHERE session_id = {free_sess_id}")
        for tok_stu in (tok_student1, tok_student5, tok_student_other):
            request("/student/attendance/qr-submit", 200, token=tok_stu, body={"token": qr_free, "action": "CHECK_OUT"})

        request(f"/industry/sessions/{paid_sess_id}/attendance/window/open", 200, token=tok_ind_sup, post=True)
        qr_paid = request(f"/industry/sessions/{paid_sess_id}/attendance/qr", 201, token=tok_ind_sup, post=True)[1]["token"]
        request("/student/attendance/qr-submit", 200, token=tok_student3, body={"token": qr_paid, "action": "CHECK_IN"})
        fixture_sql(f"UPDATE attendance_records SET check_in_at = UTC_TIMESTAMP(6) - INTERVAL 40 MINUTE WHERE session_id = {paid_sess_id}")
        request("/student/attendance/qr-submit", 200, token=tok_student3, body={"token": qr_paid, "action": "CHECK_OUT"})

        fixture_sql(f"UPDATE exposure_sessions SET end_at = UTC_TIMESTAMP() - INTERVAL 5 MINUTE WHERE id IN ({free_sess_id}, {paid_sess_id})")
        for sid in (free_sess_id, paid_sess_id):
            request(f"/industry/sessions/{sid}/attendance/window/close", 200, token=tok_ind_sup, post=True)
            request(f"/industry/sessions/{sid}/attendance/finalize", 200, token=tok_industry1, post=True)

        # Assessments: assign mentor1, publish student1 (after RETURNED v1 -> v2 APPROVED), student3, student_other; keep student5 APPROVED (unpublished)
        request(f"/industry/sessions/{free_sess_id}/mentors", 201, token=tok_ind_sup, body={"mentorUserId": mentor1_id})
        free_roster = request(f"/industry/sessions/{free_sess_id}/attendance", 200, token=tok_ind_sup)[1]["roster"]["items"]
        paid_roster = request(f"/industry/sessions/{paid_sess_id}/attendance", 200, token=tok_ind_sup)[1]["roster"]["items"]
        s1_pid = next(i["id"] for i in free_roster if i["studentUserId"] == student1_id)
        s2_pid = next(i["id"] for i in free_roster if i["studentUserId"] == student2_id)
        s5_pid = next(i["id"] for i in free_roster if i["studentUserId"] == student5_id)
        s_other_pid = next(i["id"] for i in free_roster if i["studentUserId"] == student_other_id)
        s3_pid = next(i["id"] for i in paid_roster if i["studentUserId"] == student3_id)
        s4_pid = int(fixture_sql(f"SELECT id FROM booking_participants WHERE booking_id={paid_unpaid['id']}"))

        # student1 v1 RETURNED -> v2 APPROVED & PUBLISHED
        a1_v1 = request("/industry/assessments", 201, token=tok_mentor1, body={
            "bookingParticipantId": s1_pid,
            "criterionScores": criteria_payload([4, 4, 4, 4, 4, 4]),
            "skillRatings": [{"skillCode": "INDUSTRIAL_SAFETY", "skillName": "Industrial Safety Compliance", "rating": 4}],
            "mentorFeedback": "Initial evaluation feedback v1.",
        })[1]["id"]
        request(f"/industry/assessments/{a1_v1}/submit", 200, token=tok_mentor1, post=True)
        request(f"/college/assessments/{a1_v1}/review", 200, token=tok_faculty1,
                body={"decision": "RETURNED", "rationale": "Please verify CNC tolerance scores."})
        a1_v2 = request(f"/industry/assessments/{a1_v1}/revise", 201, token=tok_mentor1, post=True)[1]["id"]
        request(f"/industry/assessments/{a1_v2}", 200, token=tok_mentor1, method="PUT", body={
            "criterionScores": criteria_payload([5, 5, 4, 4, 5, 4]),
            "skillRatings": [
                {"skillCode": "INDUSTRIAL_SAFETY", "skillName": "Industrial Safety Compliance", "rating": 5},
                {"skillName": "CNC Calibration", "category": "Machining", "rating": 5},
            ],
            "mentorFeedback": "Demonstrated safe CNC calibration and documentation accuracy.",
        })
        request(f"/industry/assessments/{a1_v2}/submit", 200, token=tok_mentor1, post=True)
        request(f"/college/assessments/{a1_v2}/review", 200, token=tok_faculty1,
                body={"decision": "APPROVED", "rationale": "Verified Mech assessment v2."})
        request(f"/industry/assessments/{a1_v2}/publish", 200, token=tok_industry1, post=True)

        # student3 (CSE paid settled) PUBLISHED
        a3 = request("/industry/assessments", 201, token=tok_industry1, body={
            "bookingParticipantId": s3_pid,
            "criterionScores": criteria_payload([5, 4, 5, 5, 5, 4]),
            "skillRatings": [{"skillName": "Robotics Safety Protocol", "category": "Safety", "rating": 5}],
            "mentorFeedback": "Strong robotics lab execution and safety compliance.",
        })[1]["id"]
        request(f"/industry/assessments/{a3}/submit", 200, token=tok_industry1, post=True)
        request(f"/college/assessments/{a3}/review", 200, token=tok_college1,
                body={"decision": "APPROVED", "rationale": "Approved CSE robotics lab assessment."})
        request(f"/industry/assessments/{a3}/publish", 200, token=tok_industry1, post=True)

        # student_other (College 2) PUBLISHED
        a_other = request("/industry/assessments", 201, token=tok_industry1, body={
            "bookingParticipantId": s_other_pid,
            "criterionScores": criteria_payload([4, 4, 4, 4, 4, 4]),
            "skillRatings": [{"skillName": "Equipment Handling", "rating": 4}],
            "mentorFeedback": "Consistent attendance and practical handling.",
        })[1]["id"]
        request(f"/industry/assessments/{a_other}/submit", 200, token=tok_industry1, post=True)
        request(f"/college/assessments/{a_other}/review", 200, token=tok_college2,
                body={"decision": "APPROVED", "rationale": "Approved Other College assessment."})
        request(f"/industry/assessments/{a_other}/publish", 200, token=tok_industry1, post=True)

        # student5 stays APPROVED but UNPUBLISHED
        a5 = request("/industry/assessments", 201, token=tok_industry1, body={
            "bookingParticipantId": s5_pid,
            "criterionScores": criteria_payload([4, 4, 4, 4, 4, 4]),
            "skillRatings": [{"skillName": "Technical Execution", "rating": 4}],
            "mentorFeedback": "Approved waiting publication.",
        })[1]["id"]
        request(f"/industry/assessments/{a5}/submit", 200, token=tok_industry1, post=True)
        request(f"/college/assessments/{a5}/review", 200, token=tok_faculty1,
                body={"decision": "APPROVED", "rationale": "Approved unpublished check."})

        # 2. Backup V12 -> restore -> apply V13 -> verify full V12 content preservation
        content_query = (
            "SELECT id, email_normalized, status FROM users ORDER BY id; "
            "SELECT id, booking_reference, participant_count, booking_status, payment_status FROM bookings ORDER BY id; "
            "SELECT id, booking_id, student_user_id, is_active FROM booking_participants ORDER BY id; "
            "SELECT id, booking_participant_id, status FROM attendance_records ORDER BY id; "
            "SELECT id, booking_participant_id, version, is_current_version, status, overall_score FROM assessments ORDER BY id; "
            "SELECT id, payment_reference, booking_id, amount_minor, status FROM payment_transactions ORDER BY id; "
            "SELECT id, opportunity_id, booked_count, state FROM exposure_sessions ORDER BY id;"
        )
        v12_before = fixture_sql(content_query)
        stop(app)
        app = None

        backup = WORK / "pre-v13.sql"
        local_mysql = ["--no-defaults", "--protocol=TCP", "-h127.0.0.1", f"-P{db_port}", "-uroot"]
        subprocess.run([MYSQL / "mysqldump.exe", *local_mysql, "--single-transaction", "--quick",
                        "--no-tablespaces", "--set-gtid-purged=OFF", "--triggers",
                        f"--result-file={backup}", SCHEMA], check=True, timeout=30)
        assert backup.stat().st_size > 0
        restore = SCHEMA + "_v13_restore"
        sql(db_port, f"CREATE DATABASE {restore}")
        with backup.open("rb") as dump:
            subprocess.run([MYSQL / "mysql.exe", *local_mysql, restore], stdin=dump, check=True, timeout=30)
        assert sql(db_port, f"USE {restore}; {content_query}") == v12_before
        assert sql(db_port, f"USE {restore}; SELECT MAX(CAST(version AS UNSIGNED)) FROM flyway_schema_history WHERE success=1") == "12"
        print("Disposable V12 backup and restore content comparison passed.", flush=True)

        app = start(13)
        wait_for(lambda: request("/health/db", 200), app)
        assert fixture_sql(
            "SELECT GROUP_CONCAT(version ORDER BY installed_rank) FROM flyway_schema_history WHERE success=1"
        ) == "1,2,3,4,5,6,7,8,9,10,11,12,13"
        assert fixture_sql(content_query) == v12_before
        print("V13 migration and V12 record-content preservation passed.", flush=True)

        # 3. Exposure Passport verification & department scoping
        p1 = request("/student/passport", 200, token=tok_student1)[1]
        assert p1["student"]["rollNumber"] == "22ME001"
        assert p1["summary"]["totalVerifiedExposures"] == 1
        assert p1["summary"]["industriesEngaged"] == 1
        assert p1["summary"]["verifiedSkillsCount"] == 2
        assert p1["summary"]["issuedValidCertificatesCount"] == 0
        assert p1["summary"]["totalScheduledMinutes"] > 0 and p1["summary"]["totalVerifiedMinutes"] > 0
        assert p1["summary"]["exposureTypeBreakdown"]["PRACTICAL_TRAINING"] == 1
        # Ineligible / incomplete students get 0 verified exposures
        assert request("/student/passport", 200, token=tok_student2)[1]["summary"]["totalVerifiedExposures"] == 0
        assert request("/student/passport", 200, token=tok_student5)[1]["summary"]["totalVerifiedExposures"] == 0

        # Faculty coordinator (Mech dept 10) sees only Mech student1, not CSE student3 or Other College student_other
        fac_cred = request("/college/credentials/exposures", 200, token=tok_faculty1)[1]
        assert fac_cred["summary"]["verifiedExposuresCount"] == 1
        assert all(e["studentName"] == "Aarav Mechanical" for e in fac_cred["exposures"]["items"])
        col_cred = request("/college/credentials/exposures", 200, token=tok_college1)[1]
        assert col_cred["summary"]["verifiedExposuresCount"] == 2
        print("Exposure passport aggregation, non-duplicate v2 count, duration tracking, and college isolation passed.", flush=True)

        # 4. Certificate Eligibility, Roles, Concurrent Issuance & Snapshot Integrity
        request("/industry/certificates", 403, token=tok_ind_sup, body={"bookingParticipantId": s1_pid})
        request("/industry/certificates", 403, token=tok_mentor1, body={"bookingParticipantId": s1_pid})
        assert request("/industry/certificates/eligibility", 200, token=tok_mentor2)[1]["totalElements"] == 0

        for bad_pid in (s2_pid, s4_pid, s5_pid):
            request("/industry/certificates", 409, token=tok_industry1, body={"bookingParticipantId": bad_pid})

        def concurrent_issue(_):
            return api(app_port, "/industry/certificates", (201, 409), token=tok_industry1,
                       body={"bookingParticipantId": s1_pid})

        with concurrent.futures.ThreadPoolExecutor(max_workers=2) as pool:
            res_iss = list(pool.map(concurrent_issue, range(2)))
        assert sum(1 for st, _, _ in res_iss if st == 201) == 1
        assert sum(1 for st, _, _ in res_iss if st == 409) == 1
        cert1 = next(d for st, d, _ in res_iss if st == 201)
        c1_id = cert1["id"]
        assert cert1["status"] == "ISSUED" and cert1["rollNumber"] is None
        assert fixture_sql(f"SELECT COUNT(*) FROM certificates WHERE booking_participant_id={s1_pid} AND status='ISSUED'") == "1"

        # Mutate student profile name in DB -> issued certificate snapshot & serial stay immutable!
        fixture_sql(f"UPDATE account_registrations SET display_name='Aarav Renamed' WHERE user_id={student1_id}")
        cert1_stu = request(f"/student/certificates/{c1_id}", 200, token=tok_student1)[1]
        assert cert1_stu["studentName"] == "Aarav Mechanical" and cert1_stu["rollNumber"] == "22ME001"
        fixture_sql(f"UPDATE account_registrations SET display_name='Aarav Mechanical' WHERE user_id={student1_id}")

        # Passport valid certificate count incremented cleanly
        assert request("/student/passport", 200, token=tok_student1)[1]["summary"]["issuedValidCertificatesCount"] == 1

        # Cross-student / cross-college / cross-industry / unassigned mentor isolation
        request(f"/student/certificates/{c1_id}", 404, token=tok_student2)
        request(f"/student/certificates/{c1_id}/download", 404, token=tok_student2)
        request(f"/college/certificates/{c1_id}", 404, token=tok_college2)
        request(f"/industry/certificates/{c1_id}", 404, token=tok_industry2)
        request(f"/industry/certificates/{c1_id}", 403, token=tok_mentor2)

        # Paid settled CSE student3 certificate
        cert3 = request("/industry/certificates", 201, token=tok_industry1, body={"bookingParticipantId": s3_pid})[1]
        request(f"/college/certificates/{cert3['id']}", 404, token=tok_faculty1)  # Mech coordinator blocked from CSE
        request(f"/college/certificates/{cert3['id']}", 200, token=tok_college1)
        print("Certificate eligibility, role enforcement, concurrency lock, snapshot immutability, and isolation passed.", flush=True)

        # 5. PDF Generation Validation, Independent QR Decoding & Public Verification Privacy
        pdf_status, pdf_bytes, pdf_hdrs = request(f"/student/certificates/{c1_id}/download", 200, token=tok_student1)
        assert pdf_status == 200 and "application/pdf" in pdf_hdrs.get("Content-Type", "")
        assert "no-store" in pdf_hdrs.get("Cache-Control", "")
        if args.save_sample_pdf:
            Path(args.save_sample_pdf).parent.mkdir(parents=True, exist_ok=True)
            Path(args.save_sample_pdf).write_bytes(pdf_bytes)
        pages, page_w, page_h, pdf_text, page_img = inspect_pdf_with_pdfbox(pdf_bytes, java)
        assert pages == 1 and page_w > page_h
        assert cert1["serialNumber"] in pdf_text and "Aarav Mechanical" in pdf_text
        assert "REVOKED - INVALID CREDENTIAL" not in pdf_text
        assert "22ME001" not in pdf_text and "student1@example.test" not in pdf_text

        # Independently decode both PNG Data URL QR and the vector QR rendered inside the PDF page
        decoded_url = decode_qr_data_url(cert1["verificationQrDataUrl"])
        scale = 300.0 / 72.0
        qr_crop = page_img.crop((
            int((page_w - 54.0 - 114.0 - 2.0) * scale),
            int((page_h - 82.0 - 114.0 - 2.0) * scale),
            int((page_w - 54.0 + 2.0) * scale),
            int((page_h - 82.0 + 2.0) * scale),
        ))
        decoded_pdf_qr_url = decode_qr_image(qr_crop)
        assert decoded_url == cert1["verificationUrl"] and decoded_pdf_qr_url == decoded_url and "?token=" in decoded_url
        qr_token = decoded_url.split("?token=", 1)[1]

        _, pub_masked, pub_hdrs = request(f"/public/certificates/verify?reference={qr_token}", 200)
        assert "no-store" in pub_hdrs.get("Cache-Control", "")
        assert pub_masked["outcome"] == "VALID" and pub_masked["recipientLabel"] == "A*** M***"
        pub_json_str = json.dumps(pub_masked)
        assert "student1@example.test" not in pub_json_str and "22ME001" not in pub_json_str

        # Opt-in consent -> public label shows consented name
        request("/student/passport/preferences", 200, token=tok_student1, method="PUT",
                body={"publicRecipientNameConsent": True})
        pub_consented = request(f"/public/certificates/verify?reference={cert1['serialNumber']}", 200)[1]
        assert pub_consented["outcome"] == "VALID" and pub_consented["recipientLabel"] == "Aarav Mechanical"
        request("/student/passport/preferences", 200, token=tok_student1, method="PUT",
                body={"publicRecipientNameConsent": False})

        # Unknown reference -> NOT_FOUND
        assert request("/public/certificates/verify?reference=EXP-CERT-DOESNOTEXIST", 200)[1]["outcome"] == "NOT_FOUND"
        print("PDF content, independent QR decoding, and privacy-preserving public verification passed.", flush=True)

        # 6. Revocation, Reissuance, History & Pre-V13 Evidence Consistency
        request(f"/industry/certificates/{c1_id}/revoke", 403, token=tok_ind_sup, body={"reason": "Supervisor attempt"})
        rev_res = request(f"/industry/certificates/{c1_id}/revoke", 200, token=tok_industry1,
                          body={"reason": "Issued with incorrect session date notation."})[1]
        assert rev_res["status"] == "REVOKED"
        request(f"/industry/certificates/{c1_id}/revoke", 409, token=tok_industry1,
                body={"reason": "Duplicate revocation attempt"})

        pub_rev = request(f"/public/certificates/verify?reference={qr_token}", 200)[1]
        assert pub_rev["outcome"] == "REVOKED" and pub_rev["status"] == "REVOKED"
        _, rev_pdf, _ = request(f"/college/certificates/{c1_id}/download", 200, token=tok_faculty1)
        _, _, _, rev_text, _ = inspect_pdf_with_pdfbox(rev_pdf, java)
        assert "REVOKED - INVALID CREDENTIAL" in rev_text
        assert request("/student/passport", 200, token=tok_student1)[1]["summary"]["issuedValidCertificatesCount"] == 0

        # Reissue replacement -> brand-new certificate linked to old revoked ID; old stays REVOKED!
        cert1_re = request(f"/industry/certificates/{c1_id}/reissue", 201, token=tok_industry1, body={
            "title": "Reissued CNC Practical Certificate",
        })[1]
        assert cert1_re["id"] != c1_id and cert1_re["serialNumber"] != cert1["serialNumber"]
        assert cert1_re["replacesCertificateId"] == c1_id and cert1_re["status"] == "ISSUED"
        request(f"/industry/certificates/{c1_id}/reissue", 409, token=tok_industry1, post=True)
        assert request(f"/public/certificates/verify?reference={qr_token}", 200)[1]["outcome"] == "REVOKED"
        assert request(f"/public/certificates/verify?reference={cert1_re['serialNumber']}", 200)[1]["outcome"] == "VALID"

        # Existing V12 evidence completely intact
        assert fixture_sql(content_query) == v12_before
        print("Certificate revocation, reissuance lineage, and V12 evidence preservation passed.", flush=True)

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
