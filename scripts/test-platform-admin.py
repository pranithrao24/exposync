"""Stage 2.1 acceptance against a new loopback MySQL instance and a copy of the packaged API."""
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
import struct
import subprocess
import time
import zlib

ROOT = Path(__file__).resolve().parents[1]
MYSQL = Path(os.environ.get("EXPOSYNC_TEST_MYSQL_BIN", r"C:\Program Files\MySQL\MySQL Server 8.0\bin"))
WORK = ROOT / ".cache" / ("platform-admin-test-" + secrets.token_hex(6))
PASSWORD = secrets.token_urlsafe(24)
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


def stop(service):
    if service is not None and service.poll() is None:
        service.terminate()
        service.wait(timeout=15)


def png():
    def chunk(kind, value):
        return struct.pack(">I", len(value)) + kind + value + struct.pack(">I", zlib.crc32(kind + value))
    header = struct.pack(">IIBBBBB", 1, 1, 8, 2, 0, 0, 0)
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", header) + chunk(b"IDAT", zlib.compress(b"\x00\x09\x95\x99")) + chunk(b"IEND", b"")


def multipart(registration=None, college=False, image=None):
    boundary = secrets.token_hex(12)
    fields = ["institution", "representative"] + (["affiliation"] if college else [])
    parts = []
    if registration:
        parts.append(b'Content-Disposition: form-data; name="registration"\r\nContent-Type: application/json\r\n\r\n'
                     + json.dumps(registration).encode())
    for name in fields:
        parts.append(f'Content-Disposition: form-data; name="{name}"; filename="fixture.png"\r\n'
                     'Content-Type: image/png\r\n\r\n'.encode() + (png() if image is None else image))
    delimiter = ("--" + boundary).encode()
    body = b"".join(delimiter + b"\r\n" + part + b"\r\n" for part in parts) + delimiter + b"--\r\n"
    return body, "multipart/form-data; boundary=" + boundary


def api(port, path, expected, *, body=None, token=None, cookie=None, post=False, files=None, source="127.0.0.1"):
    connection = http.client.HTTPConnection("127.0.0.1", port, timeout=25, source_address=(source, 0))
    headers = {"X-ExpoSync-Auth": "1"}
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
        connection.request("POST" if payload is not None or post else "GET", "/api/v1" + path, payload, headers)
        response = connection.getresponse()
        allowed = expected if isinstance(expected, tuple) else (expected,)
        assert response.status in allowed, (path, response.status, allowed)
        raw = response.read()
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
    mysql = [MYSQL / "mysqld.exe", "--no-defaults", f"--datadir={WORK / 'db'}", f"--log-error={WORK / 'mysql.log'}"]
    subprocess.run([*mysql, "--initialize-insecure"], check=True, capture_output=True, timeout=90)
    db = app = None
    try:
        db = subprocess.Popen([*mysql, f"--port={db_port}", "--bind-address=127.0.0.1", "--mysqlx=OFF"],
                              stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        wait_for(lambda: sql(db_port, "SELECT 1"), db)
        database_password = secrets.token_hex(24)
        sql(db_port, f"CREATE DATABASE {SCHEMA}; CREATE USER 'fixture'@'127.0.0.1' IDENTIFIED BY '{database_password}';"
                     f"GRANT ALL ON {SCHEMA}.* TO 'fixture'@'127.0.0.1';")
        environment = {k: v for k, v in os.environ.items() if not k.startswith(("EXPOSYNC_", "SPRING_"))}
        environment.update(EXPOSYNC_DB_URL=f"jdbc:mysql://127.0.0.1:{db_port}/{SCHEMA}",
                           EXPOSYNC_DB_USERNAME="fixture", EXPOSYNC_DB_PASSWORD=database_password,
                           EXPOSYNC_FLYWAY_USERNAME="fixture", EXPOSYNC_FLYWAY_PASSWORD=database_password,
                           EXPOSYNC_JWT_SECRET=base64.b64encode(secrets.token_bytes(32)).decode(),
                           EXPOSYNC_EMAIL_MODE="disabled")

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
                    "(1,'COLLEGE','Existing College',UTC_TIMESTAMP()),(2,'COLLEGE','Other College',UTC_TIMESTAMP());")
        stop(app)
        app = start(4)
        wait_for(lambda: request("/health/db", 200), app)
        assert fixture_sql("SELECT GROUP_CONCAT(version ORDER BY installed_rank) FROM flyway_schema_history WHERE success=1") == "1,2,3,4"
        assert fixture_sql("SELECT COUNT(*) FROM organizations WHERE id IN (1,2) AND verified_at IS NOT NULL AND suspended_at IS NULL") == "2"
        assert fixture_sql("SELECT COUNT(*) FROM organization_verification_documents") == "0"

        def login(name, expected=200, source="127.0.0.1"):
            _, result, headers = request("/auth/login", expected, source=source, body={
                "email": name + "@example.test", "password": PASSWORD})
            return result.get("accessToken"), (headers.get("Set-Cookie") or "").split(";")[0]

        registration = {"email": "student@example.test", "password": PASSWORD, "displayName": "Fixture Student", "collegeId": 1}
        request("/auth/register/student", 202, body=registration)
        student_id = int(fixture_sql("SELECT id FROM users WHERE email_normalized='student@example.test'"))
        for username, role, organization in [("admin", "PLATFORM_ADMIN", None), ("second", "PLATFORM_ADMIN", None),
                                             ("college", "COLLEGE_ADMIN", 1), ("other", "COLLEGE_ADMIN", 2)]:
            subject = "'fixture-google-link'" if username == "admin" else "NULL"
            fixture_sql("INSERT INTO users (email_normalized,password_hash,status,email_verified_at,google_subject) "
                        f"SELECT '{username}@example.test',password_hash,'ACTIVE',UTC_TIMESTAMP(),{subject} FROM users WHERE id={student_id};")
            account = fixture_sql(f"SELECT id FROM users WHERE email_normalized='{username}@example.test'")
            fixture_sql(f"INSERT INTO user_roles SELECT {account},id,UTC_TIMESTAMP() FROM roles WHERE code='{role}';")
            if organization:
                fixture_sql("INSERT INTO account_registrations (user_id,organization_id,display_name,verified_at) "
                            f"VALUES ({account},{organization},'{username}',UTC_TIMESTAMP());")

        admin, _ = login("admin")
        college, college_cookie = login("college")
        other, _ = login("other")
        request("/admin/overview", 401)
        request("/admin/overview", 403, token=college)
        request("/admin/audit", 403, token=other)
        request("/admin/organizations?size=101", 400, token=admin)
        _, summary, _ = request("/admin/overview", 200, token=admin)
        assert summary["statistics"]["colleges"] == 2 and summary["statistics"]["students"] == 1
        assert not summary["recentActivity"]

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
        request(f"/admin/organizations/{rejected}/decision", 204, token=admin, body=dict(action="REJECT", reason="Fixture rejection."))
        login("rejected", 401)
        login("pending")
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
        assert {"DOCUMENT_DOWNLOADED", "DOCUMENT_REVIEWED", "ORGANIZATION_APPROVE", "ORGANIZATION_REJECT",
                "ORGANIZATION_SUSPEND", "ORGANIZATION_REACTIVATE"} <= {entry["action"] for entry in audits["items"]}
        print("Disposable MySQL upgrade, API authorization and lifecycle checks passed.", flush=True)

        subprocess.run(["node", str(ROOT / "scripts/test-platform-admin-browser.cjs"), str(app_port)],
                       env=dict(os.environ, EXPOSYNC_FIXTURE_PASSWORD=PASSWORD), check=True, timeout=140)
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
    finally:
        stop(app)
        stop(db)


if __name__ == "__main__":
    main()
