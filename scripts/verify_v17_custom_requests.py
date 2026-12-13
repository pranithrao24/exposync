"""Phase 13.2 isolated MySQL 9.7.4 + Spring Boot verification for V17 College Custom Exposure Requests."""
import base64
import concurrent.futures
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

WORK = ROOT / ".cache" / ("custom-req-v17-test-" + secrets.token_hex(6))
SCHEMA = "railway_v17_verify"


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
                err_tail = "\n".join((WORK / "backend.err.log").read_text(encoding="utf-8", errors="replace").splitlines()[-30:])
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


def http_json(port: int, method: str, path: str, token: str | None = None, payload=None):
    headers = {"Accept": "application/json", "X-ExpoSync-Auth": "1"}
    body = None
    if token:
        headers["Authorization"] = f"Bearer {token}"
    if payload is not None:
        headers["Content-Type"] = "application/json"
        body = json.dumps(payload).encode("utf-8")
    conn = http.client.HTTPConnection("127.0.0.1", port, timeout=15)
    conn.request(method, path, body=body, headers=headers)
    resp = conn.getresponse()
    raw = resp.read()
    conn.close()
    parsed = json.loads(raw.decode("utf-8")) if raw else None
    return resp.status, parsed


def login(port: int, email: str, password: str) -> tuple[str, int]:
    st, body = http_json(port, "POST", "/api/v1/auth/login", payload={"email": email, "password": password})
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
            "EXPOSYNC_PUBLIC_VERIFY_BASE_URL": "http://localhost:5173/verify-certificate",
        })

        app_proc = subprocess.Popen(
            [str(JAVA_EXE), "-jar", str(jar_path), f"--server.port={app_port}", "--server.address=127.0.0.1"],
            env=clean_env,
            cwd=str(WORK),
            stdout=(WORK / "backend.out.log").open("w", encoding="utf-8"),
            stderr=(WORK / "backend.err.log").open("w", encoding="utf-8"),
        )
        wait_for_health(app_port, app_proc)

        # Verify Flyway V16 + V17 applied cleanly and baseline rows preserved
        v17_row = run_sql(
            mysql_port,
            "SELECT MAX(CAST(version AS UNSIGNED)), SUM(success=1), SUM(success=0), "
            "(SELECT COUNT(*) FROM users), (SELECT COUNT(*) FROM organizations), "
            "(SELECT COUNT(*) FROM subscription_plans), (SELECT COUNT(*) FROM organization_verification_documents), "
            "(SELECT COUNT(*) FROM admin_audit_events), "
            "(SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE()) "
            "FROM flyway_schema_history;",
            database=SCHEMA,
        ).split("\t")
        assert v17_row[0] == "17" and v17_row[1] == "17" and v17_row[2] == "0", f"Flyway mismatch: {v17_row}"
        assert v17_row[3:7] == ["7", "2", "4", "5"], f"Baseline records altered: {v17_row}"
        assert int(v17_row[8]) == 67, f"Expected 67 tables after V17, got {v17_row[8]}"

        col_admin_tok, _ = login(app_port, "college.admin@exposync.example", creds["college.admin@exposync.example"])
        faculty_tok, _ = login(app_port, "faculty@exposync.example", creds["faculty@exposync.example"])
        ind_admin_tok, _ = login(app_port, "industry.admin@exposync.example", creds["industry.admin@exposync.example"])
        sup_tok, _ = login(app_port, "supervisor@exposync.example", creds["supervisor@exposync.example"])
        mentor_tok, _ = login(app_port, "mentor@exposync.example", creds["mentor@exposync.example"])
        student_tok, student_id = login(app_port, "student@exposync.example", creds["student@exposync.example"])

        # 1. Verified industry lookup and role negative checks
        st, industries = http_json(app_port, "GET", "/api/v1/college/industries", faculty_tok)
        assert st == 200 and len(industries) == 1 and industries[0]["id"] == 2
        st, _ = http_json(app_port, "GET", "/api/v1/college/industries", student_tok)
        assert st == 403
        st, _ = http_json(app_port, "GET", "/api/v1/industry/custom-requests", student_tok)
        assert st == 403

        # Bad dates, zero count, and cross-department request denied
        st, _ = http_json(app_port, "POST", "/api/v1/college/custom-requests", faculty_tok, {
            "industryId": 2, "title": "Bad Dates", "exposureType": "INDUSTRIAL_VISIT",
            "participantCount": 15, "preferredStartDate": "2027-02-10", "preferredEndDate": "2027-02-01",
            "learningObjectives": "Test invalid dates on custom request."
        })
        assert st == 400
        st, _ = http_json(app_port, "POST", "/api/v1/college/custom-requests", faculty_tok, {
            "industryId": 2, "title": "Cross Dept", "exposureType": "INDUSTRIAL_VISIT",
            "departmentId": 999, "participantCount": 15, "preferredStartDate": "2027-02-01", "preferredEndDate": "2027-02-10",
            "learningObjectives": "Test cross-department coordinator isolation."
        })
        assert st == 403

        # 2. Save DRAFT -> verify hidden from industry -> edit DRAFT -> submit -> supervisor/mentor read-only
        st, req = http_json(app_port, "POST", "/api/v1/college/custom-requests", faculty_tok, {
            "industryId": 2,
            "title": "CSE Embedded Automation Visit",
            "exposureType": "INDUSTRIAL_VISIT",
            "participantCount": 20,
            "preferredStartDate": "2027-02-10",
            "preferredEndDate": "2027-02-14",
            "learningObjectives": "Study automated PLC assembly lines and telemetry QA workflows.",
            "submitImmediately": False,
        })
        assert st == 201 and req["status"] == "DRAFT" and req["departmentId"] == 1
        req_id = req["id"]

        st, _ = http_json(app_port, "GET", f"/api/v1/industry/custom-requests/{req_id}", ind_admin_tok)
        assert st == 404

        st, req = http_json(app_port, "PUT", f"/api/v1/college/custom-requests/{req_id}", faculty_tok, {
            "industryId": 2,
            "title": "CSE Smart Factory & PLC Visit",
            "exposureType": "INDUSTRIAL_VISIT",
            "participantCount": 25,
            "preferredStartDate": "2027-02-11",
            "preferredEndDate": "2027-02-15",
            "learningObjectives": "Study automated PLC assembly lines, telemetry QA and safety interlocks.",
            "specialRequirements": "Safety shoes and PPE required.",
        })
        assert st == 200 and req["participantCount"] == 25 and req["status"] == "DRAFT"

        st, req = http_json(app_port, "POST", f"/api/v1/college/custom-requests/{req_id}/submit", faculty_tok)
        assert st == 200 and req["status"] == "SUBMITTED"

        # Editing non-draft rejected
        st, _ = http_json(app_port, "PUT", f"/api/v1/college/custom-requests/{req_id}", faculty_tok, {
            "industryId": 2, "title": "Late Edit", "exposureType": "INDUSTRIAL_VISIT",
            "participantCount": 25, "preferredStartDate": "2027-02-11", "preferredEndDate": "2027-02-15",
            "learningObjectives": "Should be rejected after submission."
        })
        assert st == 409

        # Supervisor / mentor can read but cannot mutate
        st, sup_view = http_json(app_port, "GET", f"/api/v1/industry/custom-requests/{req_id}", sup_tok)
        assert st == 200 and sup_view["title"] == "CSE Smart Factory & PLC Visit"
        st, _ = http_json(app_port, "POST", f"/api/v1/industry/custom-requests/{req_id}/decision",
                          sup_tok, {"action": "APPROVE", "remarks": "Supervisor unauthorized"})
        assert st == 403
        st, _ = http_json(app_port, "POST", f"/api/v1/industry/custom-requests/{req_id}/decision",
                          mentor_tok, {"action": "APPROVE", "remarks": "Mentor unauthorized"})
        assert st == 403

        # 3. Industry Admin reviews -> proposes schedule -> College accepts -> CONCURRENT scheduling race
        st, req = http_json(app_port, "POST", f"/api/v1/industry/custom-requests/{req_id}/decision",
                          ind_admin_tok, {"action": "UNDER_REVIEW", "remarks": "Checking bay availability."})
        assert st == 200 and req["status"] == "UNDER_REVIEW"

        st, req = http_json(app_port, "POST", f"/api/v1/industry/custom-requests/{req_id}/decision",
                          ind_admin_tok, {"action": "APPROVE", "remarks": "Approved for February slot."})
        assert st == 200 and req["status"] == "APPROVED"

        st, req = http_json(app_port, "POST", f"/api/v1/industry/custom-requests/{req_id}/propose-schedule",
                          ind_admin_tok, {
                              "startAt": "2027-02-12T09:00:00Z",
                              "endAt": "2027-02-12T15:30:00Z",
                              "deliveryMode": "ON_SITE",
                              "location": "Automation Bay 2, Hyderabad",
                              "capacity": 30,
                              "pricingType": "FREE",
                              "notes": "Morning assembly walkthrough plus lab Q&A.",
                          })
        assert st == 200 and req["collegeScheduleResponse"] == "PENDING"

        st, req = http_json(app_port, "POST", f"/api/v1/college/custom-requests/{req_id}/respond-schedule",
                          faculty_tok, {"decision": "ACCEPT", "remarks": "Confirmed morning arrival for 25 students."})
        assert st == 200 and req["collegeScheduleResponse"] == "ACCEPTED"

        def race_schedule(_i):
            return http_json(app_port, "POST", f"/api/v1/industry/custom-requests/{req_id}/schedule", ind_admin_tok, {})

        with concurrent.futures.ThreadPoolExecutor(max_workers=4) as pool:
            race_results = list(pool.map(race_schedule, range(4)))
        statuses = sorted(r[0] for r in race_results)
        assert statuses == [200, 409, 409, 409], f"Concurrent schedule race unexpected: {statuses}"

        scheduled = next(r[1] for r in race_results if r[0] == 200)
        assert scheduled["status"] == "SCHEDULED"
        opp_id = scheduled["resultingOpportunityId"]
        session_id = scheduled["resultingSessionId"]
        assert opp_id is not None and session_id is not None

        # Post-scheduled cancellation & duplicate decision rejected
        st, _ = http_json(app_port, "POST", f"/api/v1/college/custom-requests/{req_id}/cancel",
                          col_admin_tok, {"reason": "Cannot cancel scheduled"})
        assert st == 409

        # 4. Standard College -> Industry Booking workflow using scheduled opportunity & session
        st, booking = http_json(app_port, "POST", "/api/v1/college/bookings", faculty_tok, {
            "opportunityId": opp_id,
            "sessionId": session_id,
            "departmentId": 1,
            "participantCount": 1,
            "selectedStudentIds": [student_id],
            "submitImmediately": True,
        })
        assert st == 201 and booking["bookingStatus"] == "REQUESTED" and booking["paymentStatus"] == "NOT_REQUIRED"
        booking_id = booking["id"]

        st, confirmed_booking = http_json(app_port, "POST", f"/api/v1/industry/bookings/{booking_id}/confirm", ind_admin_tok)
        assert st == 200 and confirmed_booking["bookingStatus"] == "CONFIRMED" and confirmed_booking["sessionBookedCount"] == 1

        # 5. Rejection & Cancellation scenarios
        st, req2 = http_json(app_port, "POST", "/api/v1/college/custom-requests", col_admin_tok, {
            "industryId": 2, "title": "Cleanroom Shadowing", "exposureType": "PROFESSIONAL_SHADOWING",
            "departmentId": 1, "participantCount": 10, "preferredStartDate": "2027-03-01", "preferredEndDate": "2027-03-02",
            "learningObjectives": "Observe ISO cleanroom semiconductor packaging."
        })
        assert st == 201 and req2["status"] == "SUBMITTED"
        req2_id = req2["id"]
        st, _ = http_json(app_port, "POST", f"/api/v1/industry/custom-requests/{req2_id}/decision",
                          ind_admin_tok, {"action": "REJECT", "remarks": "  "})
        assert st == 400
        st, rej = http_json(app_port, "POST", f"/api/v1/industry/custom-requests/{req2_id}/decision",
                            ind_admin_tok, {"action": "REJECT", "remarks": "Facility shutdown during requested week."})
        assert st == 200 and rej["status"] == "REJECTED"

        st, req3 = http_json(app_port, "POST", "/api/v1/college/custom-requests", col_admin_tok, {
            "industryId": 2, "title": "CNC Lathe Cancel Check", "exposureType": "SUPERVISED_EQUIPMENT_USAGE",
            "departmentId": 1, "participantCount": 8, "preferredStartDate": "2027-04-01", "preferredEndDate": "2027-04-03",
            "learningObjectives": "Supervised CNC toolpath setup and inspection."
        })
        assert st == 201
        st, cancelled = http_json(app_port, "POST", f"/api/v1/college/custom-requests/{req3['id']}/cancel",
                                  col_admin_tok, {"reason": "Academic calendar adjusted."})
        assert st == 200 and cancelled["status"] == "CANCELLED"

        # 6. Verify V16 milestone-gated completion regression check on same MySQL 9.7.4 + V17 runtime
        st, proj = http_json(app_port, "POST", "/api/v1/industry/projects", ind_admin_tok, {
            "title": "V16 Regression Milestone Check",
            "description": "Verify project completion requires every milestone approved.",
            "exposureType": "LIVE_INDUSTRY_PROJECT",
            "mode": "INDIVIDUAL",
            "objectives": "Verify mandatory milestone approval gating.",
            "capacity": 1,
            "startDate": "2026-12-20",
            "deadline": "2027-02-20",
            "publish": True,
            "milestones": [
                {"title": "Milestone 1", "dueDate": "2027-01-10"},
                {"title": "Milestone 2", "dueDate": "2027-01-20"},
            ],
        })
        assert st == 201
        p_id = proj["id"]
        m1 = proj["milestones"][0]["id"]
        m2 = proj["milestones"][1]["id"]
        st, _ = http_json(app_port, "POST", f"/api/v1/college/projects/{p_id}/nominations",
                          faculty_tok, {"studentUserId": student_id, "remarks": "V16 regression enrollment"})
        assert st == 201
        st, s1 = http_json(app_port, "POST", f"/api/v1/student/projects/{p_id}/submissions", student_tok, {
            "milestoneId": m1, "textContent": "Milestone 1 architecture writeup complete."
        })
        assert st == 201
        st, _ = http_json(app_port, "POST", f"/api/v1/industry/projects/{p_id}/submissions/{s1['id']}/review",
                          ind_admin_tok, {"decision": "APPROVE", "feedback": "M1 approved."})
        assert st == 200
        # Trying to complete before Milestone 2 is submitted/approved MUST fail with 409!
        st, _ = http_json(app_port, "POST", f"/api/v1/industry/projects/{p_id}/complete",
                          ind_admin_tok, {"reason": "Should fail while M2 pending"})
        assert st == 409
        st, s2 = http_json(app_port, "POST", f"/api/v1/student/projects/{p_id}/submissions", student_tok, {
            "milestoneId": m2, "textContent": "Milestone 2 implementation verified."
        })
        assert st == 201
        st, _ = http_json(app_port, "POST", f"/api/v1/industry/projects/{p_id}/submissions/{s2['id']}/review",
                          ind_admin_tok, {"decision": "APPROVE", "feedback": "M2 approved."})
        assert st == 200
        st, p_done = http_json(app_port, "POST", f"/api/v1/industry/projects/{p_id}/complete",
                               ind_admin_tok, {"reason": "All milestones approved."})
        assert st == 200 and p_done["status"] == "COMPLETED"

        # 7. Check notifications and history counts
        st, ind_notif = http_json(app_port, "GET", "/api/v1/notifications?type=CUSTOM_REQUEST", ind_admin_tok)
        assert st == 200 and len(ind_notif["items"]) >= 3
        hist_cnt = int(run_sql(mysql_port, "SELECT COUNT(*) FROM custom_request_status_history;", database=SCHEMA))
        assert hist_cnt >= 9, f"Expected >= 9 history rows, got {hist_cnt}"

        print(json.dumps({
            "mysqlVersion": version,
            "flywayVersion": v17_row[0],
            "tables": int(v17_row[8]),
            "preservedUsers": int(v17_row[3]),
            "preservedOrgs": int(v17_row[4]),
            "preservedPlans": int(v17_row[5]),
            "preservedDocs": int(v17_row[6]),
            "concurrentScheduleStatuses": statuses,
            "scheduledOpportunityId": opp_id,
            "scheduledSessionId": session_id,
            "bookingId": booking_id,
            "historyEvents": hist_cnt,
            "v16MilestoneGatePassed": True,
            "lifecycleVerification": "PASSED",
        }))
    finally:
        stop_processes(app_proc, mysql_proc, mysql_port)
        shutil.rmtree(WORK, ignore_errors=True)


if __name__ == "__main__":
    main()
