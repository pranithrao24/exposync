"""Phase 13.5 isolated MySQL 9.7.4 + Spring Boot verification for V19 Exposure Passport PDF Export & Revocable Sharing."""
import base64
from datetime import datetime, timedelta, timezone
import hashlib
import http.client
import json
import os
from pathlib import Path
import secrets
import shutil
import socket
import subprocess
import time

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

WORK = ROOT / ".cache" / ("passport-v19-test-" + secrets.token_hex(6))
SCHEMA = "railway_v19_verify"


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
            err_tail = ""
            if (WORK / "backend.err.log").exists():
                err_tail = "\n".join(
                    (WORK / "backend.err.log").read_text(encoding="utf-8", errors="replace").splitlines()[-30:]
                )
            raise RuntimeError(f"Backend exited early ({proc.returncode})\n{err_tail}")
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


def http_req(port: int, method: str, path: str, token: str | None = None, payload=None):
    headers = {"Accept": "application/json, application/pdf", "X-ExpoSync-Auth": "1"}
    body = None
    if token:
        headers["Authorization"] = f"Bearer {token}"
    if payload is not None:
        headers["Content-Type"] = "application/json"
        body = json.dumps(payload).encode("utf-8")
    conn = http.client.HTTPConnection("127.0.0.1", port, timeout=20)
    conn.request(method, path, body=body, headers=headers)
    resp = conn.getresponse()
    raw = resp.read()
    resp_headers = {k.lower(): v for k, v in resp.getheaders()}
    conn.close()
    parsed = None
    ct = resp_headers.get("content-type", "")
    if raw and "json" in ct:
        parsed = json.loads(raw.decode("utf-8"))
    return resp.status, parsed, raw, resp_headers


def login(port: int, email: str, password: str) -> tuple[str, int]:
    st, body, _, _ = http_req(port, "POST", "/api/v1/auth/login", payload={"email": email, "password": password})
    assert st == 200, f"Login failed with HTTP {st}"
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


def inspect_pdf_with_pdfbox(pdf_bytes: bytes, label: str) -> tuple[int, str]:
    assert pdf_bytes.startswith(b"%PDF-"), f"{label}: missing %PDF- header"
    repo = ROOT / ".cache" / "maven" / "repository"
    jars = [
        repo / "org/apache/pdfbox/pdfbox/3.0.8/pdfbox-3.0.8.jar",
        repo / "org/apache/pdfbox/pdfbox-io/3.0.8/pdfbox-io-3.0.8.jar",
        repo / "org/apache/pdfbox/fontbox/3.0.8/fontbox-3.0.8.jar",
        sorted((repo / "commons-logging/commons-logging").glob("*/*.jar"))[-1],
    ]
    cp = os.pathsep.join(str(j) for j in jars)
    helper = WORK / "PassportPdfInspector.java"
    if not helper.exists():
        helper.write_text(
            "import org.apache.pdfbox.Loader;\n"
            "import org.apache.pdfbox.pdmodel.PDDocument;\n"
            "import org.apache.pdfbox.text.PDFTextStripper;\n"
            "import java.io.File;\n"
            "import java.nio.charset.StandardCharsets;\n"
            "import java.nio.file.Files;\n"
            "public class PassportPdfInspector {\n"
            "  public static void main(String[] args) throws Exception {\n"
            "    try (PDDocument doc = Loader.loadPDF(new File(args[0]))) {\n"
            "      String text = new PDFTextStripper().getText(doc);\n"
            "      Files.writeString(new File(args[1]).toPath(), text, StandardCharsets.UTF_8);\n"
            "      System.out.println(doc.getNumberOfPages());\n"
            "    }\n"
            "  }\n"
            "}\n",
            encoding="utf-8",
        )
    pdf_file = WORK / f"{label}.pdf"
    txt_file = WORK / f"{label}.txt"
    pdf_file.write_bytes(pdf_bytes)
    res = subprocess.run([str(JAVA_EXE), "-cp", cp, str(helper), str(pdf_file), str(txt_file)],
                         capture_output=True, text=True, check=True, timeout=45)
    pages = int(res.stdout.strip().splitlines()[-1])
    return pages, txt_file.read_text(encoding="utf-8")


def criteria_payload(scores):
    codes = [
        "TECHNICAL_UNDERSTANDING",
        "PRACTICAL_PERFORMANCE",
        "PROFESSIONAL_BEHAVIOUR",
        "COMMUNICATION",
        "SAFETY_AWARENESS",
        "PARTICIPATION_ENGAGEMENT",
    ]
    return [{"criterionCode": code, "score": score, "comment": f"{code} rubric OK"} for code, score in zip(codes, scores)]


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

    emergency_name = "Jordan Vance"
    emergency_phone = "+1 555 010 9988"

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
            "EXPOSYNC_ATTENDANCE_QR_TTL_SECONDS": "300",
            "EXPOSYNC_PUBLIC_VERIFY_BASE_URL": "http://localhost:5173/verify-certificate",
            "EXPOSYNC_PUBLIC_PASSPORT_SHARE_BASE_URL": "http://localhost:5173/shared-passport",
        })

        app_proc = subprocess.Popen(
            [str(JAVA_EXE), "-jar", str(jar_path), f"--server.port={app_port}", "--server.address=127.0.0.1"],
            env=clean_env,
            cwd=str(WORK),
            stdout=(WORK / "backend.out.log").open("w", encoding="utf-8"),
            stderr=(WORK / "backend.err.log").open("w", encoding="utf-8"),
        )
        wait_for_health(app_port, app_proc)

        # 1. Verify Flyway V16-V19 applied cleanly and baseline rows preserved
        v19_row = run_sql(
            mysql_port,
            "SELECT MAX(CAST(version AS UNSIGNED)), SUM(success=1), SUM(success=0), "
            "(SELECT COUNT(*) FROM users), (SELECT COUNT(*) FROM organizations), "
            "(SELECT COUNT(*) FROM subscription_plans), (SELECT COUNT(*) FROM organization_verification_documents), "
            "(SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE()) "
            "FROM flyway_schema_history;",
            database=SCHEMA,
        ).split("\t")
        assert v19_row[0] == "19" and v19_row[1] == "19" and v19_row[2] == "0", f"Flyway mismatch: {v19_row}"
        assert v19_row[3:7] == ["7", "2", "4", "5"], f"Baseline records altered: {v19_row}"
        assert int(v19_row[7]) == 71, f"Expected 71 tables after V19, got {v19_row[7]}"

        # 2. Authenticate demonstration users
        student_tok, student_id = login(app_port, "student@exposync.example", creds["student@exposync.example"])
        col_admin_tok, _ = login(app_port, "college.admin@exposync.example", creds["college.admin@exposync.example"])
        faculty_tok, _ = login(app_port, "faculty@exposync.example", creds["faculty@exposync.example"])
        ind_admin_tok, _ = login(app_port, "industry.admin@exposync.example", creds["industry.admin@exposync.example"])
        sup_tok, _ = login(app_port, "supervisor@exposync.example", creds["supervisor@exposync.example"])
        mentor_tok, mentor_id = login(app_port, "mentor@exposync.example", creds["mentor@exposync.example"])

        # Seed V18 private contact & safety consent for student so we prove they NEVER leak into Passport PDF / Public share!
        st, _, _, _ = http_req(app_port, "PUT", "/api/v1/student/emergency-contact", student_tok, {
            "contactName": emergency_name,
            "relationship": "Guardian",
            "phone": emergency_phone,
        })
        assert st == 200
        st, _, _, _ = http_req(app_port, "POST", "/api/v1/student/safety-consent", student_tok, {
            "policyVersion": "2026-v1",
            "accepted": True,
        })
        assert st == 200

        # Empty passport PDF export & default sharing disabled check
        st, empty_pdf, empty_raw, empty_hdrs = http_req(app_port, "GET", "/api/v1/student/passport/export/pdf", student_tok)
        assert st == 200 and empty_hdrs.get("cache-control") == "no-store"
        empty_pages, empty_text = inspect_pdf_with_pdfbox(empty_raw, "empty_passport")
        assert empty_pages == 1 and "No verified industrial exposures have been recorded yet." in empty_text
        assert emergency_name not in empty_text and emergency_phone not in empty_text
        assert "student@exposync.example" not in empty_text

        st, existing_shares, _, _ = http_req(app_port, "GET", "/api/v1/student/passport/shares", student_tok)
        assert st == 200 and existing_shares == [], "Existing student must not have sharing enabled automatically"

        # 3. Execute real FREE exposure lifecycle using supported APIs (wait for actual session end!)
        st, opp, _, _ = http_req(app_port, "POST", "/api/v1/industry/opportunities", ind_admin_tok, {
            "title": "CNC Metrology & Robotics Orientation",
            "exposureType": "PRACTICAL_TRAINING",
            "description": "Hands-on metrology lab and safety verification session.",
            "deliveryMode": "ON_SITE",
            "location": "Automation Hall B",
            "pricingType": "FREE",
            "basePrice": 0,
            "currency": "INR",
            "status": "PUBLISHED",
        })
        assert st == 201, f"Create opportunity failed: {st}"
        opp_id = opp["id"]

        now = datetime.now(timezone.utc)
        sess_start = now + timedelta(seconds=3)
        sess_end = now + timedelta(seconds=20)
        st, sess, _, _ = http_req(app_port, "POST", f"/api/v1/industry/opportunities/{opp_id}/sessions", ind_admin_tok, {
            "title": "Fictional Cohort Batch A",
            "startAt": sess_start.strftime("%Y-%m-%dT%H:%M:%SZ"),
            "endAt": sess_end.strftime("%Y-%m-%dT%H:%M:%SZ"),
            "capacity": 5,
            "pricingType": "FREE",
            "price": 0,
            "currency": "INR",
            "state": "OPEN",
        })
        assert st == 201, f"Create session failed: {st}"
        sess_id = sess["id"]

        st, booking, _, _ = http_req(app_port, "POST", "/api/v1/college/bookings", faculty_tok, {
            "opportunityId": opp_id,
            "sessionId": sess_id,
            "departmentId": 1,
            "participantCount": 1,
            "selectedStudentIds": [student_id],
            "submitImmediately": True,
        })
        assert st == 201 and booking["bookingStatus"] == "REQUESTED" and booking["paymentStatus"] == "NOT_REQUIRED"
        booking_id = booking["id"]

        st, confirmed, _, _ = http_req(app_port, "POST", f"/api/v1/industry/bookings/{booking_id}/confirm", ind_admin_tok, {
            "remarks": "Confirmed FREE batch slot."
        })
        assert st == 200 and confirmed["bookingStatus"] == "CONFIRMED"

        # Wait cleanly until session start, open attendance window, issue QR and check-in
        wait_start = (sess_start - datetime.now(timezone.utc)).total_seconds()
        if wait_start > 0:
            time.sleep(wait_start + 0.5)

        st, _, _, _ = http_req(app_port, "POST", f"/api/v1/industry/sessions/{sess_id}/attendance/window/open", sup_tok)
        assert st == 200
        st, qr_data, _, _ = http_req(app_port, "POST", f"/api/v1/industry/sessions/{sess_id}/attendance/qr", sup_tok)
        assert st == 201
        qr_token = qr_data["token"]

        st, _, _, _ = http_req(app_port, "POST", "/api/v1/student/attendance/qr-submit", student_tok, {
            "token": qr_token,
            "action": "CHECK_IN",
        })
        assert st == 200

        # Wait past ACTUAL session end without shortening session in DB!
        remaining_sec = (sess_end - datetime.now(timezone.utc)).total_seconds()
        if remaining_sec > 0:
            time.sleep(remaining_sec + 1.5)

        st, _, _, _ = http_req(app_port, "POST", "/api/v1/student/attendance/qr-submit", student_tok, {
            "token": qr_token,
            "action": "CHECK_OUT",
        })
        assert st == 200
        st, _, _, _ = http_req(app_port, "POST", f"/api/v1/industry/sessions/{sess_id}/attendance/window/close", sup_tok)
        assert st == 200
        st, _, _, _ = http_req(app_port, "POST", f"/api/v1/industry/sessions/{sess_id}/attendance/finalize", ind_admin_tok)
        assert st == 200

        st, att_roster, _, _ = http_req(app_port, "GET", f"/api/v1/industry/sessions/{sess_id}/attendance", sup_tok)
        assert st == 200
        participant_id = next(i["id"] for i in att_roster["roster"]["items"] if i["studentUserId"] == student_id)

        st, _, _, _ = http_req(app_port, "POST", f"/api/v1/industry/sessions/{sess_id}/mentors", sup_tok, {
            "mentorUserId": mentor_id
        })
        assert st == 201

        mentor_internal_remark = "INTERNAL MENTOR REMARK MUST NOT APPEAR IN PDF"
        st, assessment, _, _ = http_req(app_port, "POST", "/api/v1/industry/assessments", mentor_tok, {
            "bookingParticipantId": participant_id,
            "criterionScores": criteria_payload([5, 4, 5, 5, 4, 5]),
            "skillRatings": [
                {"skillCode": "INDUSTRIAL_SAFETY", "skillName": "Industrial Safety Compliance", "rating": 5},
                {"skillName": "Coordinate Metrology", "category": "Quality", "rating": 5},
            ],
            "mentorFeedback": mentor_internal_remark,
        })
        assert st == 201
        assessment_id = assessment["id"]
        st, _, _, _ = http_req(app_port, "POST", f"/api/v1/industry/assessments/{assessment_id}/submit", mentor_tok)
        assert st == 200
        st, _, _, _ = http_req(app_port, "POST", f"/api/v1/college/assessments/{assessment_id}/review", faculty_tok, {
            "decision": "APPROVED",
            "rationale": "Verified performance dossier."
        })
        assert st == 200

        # Confirm unpublished assessment does NOT appear in passport yet
        st, pre_pub_passport, _, _ = http_req(app_port, "GET", "/api/v1/student/passport", student_tok)
        assert st == 200 and pre_pub_passport["summary"]["totalVerifiedExposures"] == 0

        st, _, _, _ = http_req(app_port, "POST", f"/api/v1/industry/assessments/{assessment_id}/publish", ind_admin_tok)
        assert st == 200

        st, cert, _, _ = http_req(app_port, "POST", "/api/v1/industry/certificates", ind_admin_tok, {
            "bookingParticipantId": participant_id
        })
        assert st == 201
        cert_id = cert["id"]
        cert_serial = cert["serialNumber"]

        # 4. Authenticated student passport & PDF export checks
        st, passport, _, p_hdrs = http_req(app_port, "GET", "/api/v1/student/passport", student_tok)
        assert st == 200 and p_hdrs.get("cache-control") == "no-store"
        assert passport["summary"]["totalVerifiedExposures"] == 1
        assert passport["summary"]["verifiedSkillsCount"] == 2
        assert passport["summary"]["issuedValidCertificatesCount"] == 1

        st, _, pdf_bytes, pdf_hdrs = http_req(app_port, "GET", "/api/v1/student/passport/export/pdf", student_tok)
        assert st == 200 and "application/pdf" in pdf_hdrs.get("content-type", "")
        assert pdf_hdrs.get("cache-control") == "no-store"
        pages, pdf_text = inspect_pdf_with_pdfbox(pdf_bytes, "verified_passport")
        assert pages >= 1
        assert "ExpoSync Exposure Passport" in pdf_text
        assert "CNC Metrology & Robotics Orientation" in pdf_text
        assert "ExpoSync Demo Manufacturing Technologies" in pdf_text
        assert "Coordinate Metrology" in pdf_text
        assert cert_serial in pdf_text
        for secret_val in (emergency_name, emergency_phone, "student@exposync.example", mentor_internal_remark, booking["bookingReference"]):
            assert secret_val not in pdf_text, f"Private info leaked into passport PDF: {secret_val}"

        # 5. Revocable share link lifecycle & privacy checks
        st, share_min, _, sm_hdrs = http_req(app_port, "POST", "/api/v1/student/passport/shares", student_tok, {
            "visibilityScope": "MINIMAL_VERIFIED",
            "label": "Campus Placement Share",
        })
        assert st == 201 and sm_hdrs.get("cache-control") == "no-store" and sm_hdrs.get("referrer-policy") == "no-referrer"
        share_id = share_min["id"]
        raw_token = share_min["shareToken"]
        assert raw_token.startswith("exp_ps_") and share_min["verificationUrl"].endswith(raw_token)

        # DB stores hash-only token digest (not plaintext!)
        db_digest = run_sql(mysql_port, f"SELECT token_digest FROM passport_share_links WHERE id={share_id};", database=SCHEMA)
        assert db_digest != raw_token and len(db_digest) == 64

        # Listing never returns plaintext secret again
        st, shares_list, _, _ = http_req(app_port, "GET", "/api/v1/student/passport/shares", student_tok)
        assert st == 200 and len(shares_list) == 1 and "shareToken" not in shares_list[0]
        assert raw_token not in json.dumps(shares_list)

        # Public retrieval respects masked identity by default + MINIMAL_VERIFIED omits grade/score
        st, pub_min, _, pm_hdrs = http_req(app_port, "GET", f"/api/v1/public/passport?token={raw_token}")
        assert st == 200 and pm_hdrs.get("cache-control") == "no-store" and pm_hdrs.get("referrer-policy") == "no-referrer"
        assert pub_min["student"]["publicNameDisclosed"] is False
        assert "***" in pub_min["student"]["studentDisplayName"]
        assert pub_min["exposures"][0]["grade"] is None
        assert cert_serial in json.dumps(pub_min)
        for pii in ("student@exposync.example", emergency_name, emergency_phone, mentor_internal_remark):
            assert pii not in json.dumps(pub_min)

        # Public PDF download
        st, _, pub_pdf, pp_hdrs = http_req(app_port, "GET", f"/api/v1/public/passport/pdf?token={raw_token}")
        assert st == 200 and "application/pdf" in pp_hdrs.get("content-type", "")
        assert pp_hdrs.get("cache-control") == "no-store" and pp_hdrs.get("referrer-policy") == "no-referrer"
        _, pub_pdf_text = inspect_pdf_with_pdfbox(pub_pdf, "public_passport")
        assert "***" in pub_pdf_text and "CNC Metrology & Robotics Orientation" in pub_pdf_text
        assert "student@exposync.example" not in pub_pdf_text and emergency_name not in pub_pdf_text

        # Non-student role cannot create share or download passport PDF
        for role_tok in (col_admin_tok, faculty_tok, ind_admin_tok, mentor_tok):
            st_f, _, _, _ = http_req(app_port, "POST", "/api/v1/student/passport/shares", role_tok, {"visibilityScope": "MINIMAL_VERIFIED"})
            assert st_f == 403
            st_p, _, _, _ = http_req(app_port, "GET", "/api/v1/student/passport/export/pdf", role_tok)
            assert st_p == 403

        # Revoke link and verify immediate rejection on subsequent public JSON + PDF calls
        st, rev_res, _, _ = http_req(app_port, "POST", f"/api/v1/student/passport/shares/{share_id}/revoke", student_tok, {
            "reason": "Verification complete."
        })
        assert st == 200 and rev_res["status"] == "REVOKED" and rev_res["active"] is False

        st, _, _, r_hdrs = http_req(app_port, "GET", f"/api/v1/public/passport?token={raw_token}")
        assert st == 404 and r_hdrs.get("cache-control") == "no-store" and r_hdrs.get("referrer-policy") == "no-referrer"
        st, _, _, _ = http_req(app_port, "GET", f"/api/v1/public/passport/pdf?token={raw_token}")
        assert st == 404

        # 6. Short-lived expiring share link test (natural wall-clock expiry, zero DB clock manipulation)
        short_exp = (datetime.now(timezone.utc) + timedelta(seconds=3)).strftime("%Y-%m-%dT%H:%M:%SZ")
        st, exp_share, _, _ = http_req(app_port, "POST", "/api/v1/student/passport/shares", student_tok, {
            "visibilityScope": "FULL_PORTFOLIO",
            "expiresAt": short_exp,
        })
        assert st == 201
        exp_token = exp_share["shareToken"]
        st, pub_full, _, _ = http_req(app_port, "GET", f"/api/v1/public/passport?token={exp_token}")
        assert st == 200 and pub_full["exposures"][0]["grade"] is not None

        time.sleep(4)
        st, _, _, _ = http_req(app_port, "GET", f"/api/v1/public/passport?token={exp_token}")
        assert st == 404
        st, _, _, _ = http_req(app_port, "GET", f"/api/v1/public/passport/pdf?token={exp_token}")
        assert st == 404
        st, shares_after, _, _ = http_req(app_port, "GET", "/api/v1/student/passport/shares", student_tok)
        assert st == 200 and next(s for s in shares_after if s["id"] == exp_share["id"])["status"] == "EXPIRED"

        # 7. Certificate revocation regression + revoked certificates excluded from Passport PDF
        st, cert_rev, _, _ = http_req(app_port, "POST", f"/api/v1/industry/certificates/{cert_id}/revoke", ind_admin_tok, {
            "reason": "Administrative regression verification check."
        })
        assert st == 200 and cert_rev["status"] == "REVOKED"

        st, pub_cert_res, _, _ = http_req(app_port, "GET", f"/api/v1/public/certificates/verify?reference={cert_serial}")
        assert st == 200 and pub_cert_res["outcome"] == "REVOKED"

        st, _, post_rev_pdf, _ = http_req(app_port, "GET", "/api/v1/student/passport/export/pdf", student_tok)
        assert st == 200
        _, post_rev_text = inspect_pdf_with_pdfbox(post_rev_pdf, "passport_after_cert_revoked")
        assert cert_serial not in post_rev_text, "Revoked certificate serial must not appear as valid in Passport PDF"

        # 8. Confirm zero raw tokens leaked into server logs or credential_audit_events
        audit_text = run_sql(
            mysql_port,
            f"SELECT IFNULL(details, '') FROM credential_audit_events WHERE student_user_id={student_id};",
            database=SCHEMA,
        )
        for tok in (raw_token, exp_token):
            assert tok not in audit_text, "Raw share token leaked into audit table"
        for log_name in ("backend.out.log", "backend.err.log"):
            log_text = (WORK / log_name).read_text(encoding="utf-8", errors="replace")
            for secret in (raw_token, exp_token, emergency_name, emergency_phone):
                assert secret not in log_text, f"Sensitive value leaked into {log_name}"

        print("VERIFY_V19_STATUS=PASSED")
        print(f"FLYWAY_MAX={v19_row[0]} FLYWAY_OK={v19_row[1]} TABLES={v19_row[7]}")
        print("PDF_EXPORT=PASSED REVOCABLE_SHARING=PASSED EXPIRY=PASSED PRIVACY_CHECKS=PASSED CERT_REGRESSION=PASSED")
    finally:
        stop_processes(app_proc, mysql_proc, mysql_port)
        shutil.rmtree(WORK, ignore_errors=True)


if __name__ == "__main__":
    main()
