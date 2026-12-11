CREATE TABLE attendance_windows (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    session_id BIGINT NOT NULL,
    industry_id BIGINT NOT NULL,
    status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'OPEN',
    opened_by BIGINT NOT NULL,
    opened_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    closed_by BIGINT NULL,
    closed_at DATETIME(6) NULL,
    finalized_by BIGINT NULL,
    finalized_at DATETIME(6) NULL,
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
        ON UPDATE CURRENT_TIMESTAMP(6),
    CONSTRAINT uq_attendance_window_session UNIQUE (session_id),
    CONSTRAINT ck_attendance_window_status CHECK (status IN ('OPEN', 'CLOSED', 'FINALIZED')),
    CONSTRAINT fk_attendance_window_session FOREIGN KEY (session_id) REFERENCES exposure_sessions (id),
    CONSTRAINT fk_attendance_window_industry FOREIGN KEY (industry_id) REFERENCES organizations (id),
    CONSTRAINT fk_attendance_window_opener FOREIGN KEY (opened_by) REFERENCES users (id),
    CONSTRAINT fk_attendance_window_closer FOREIGN KEY (closed_by) REFERENCES users (id),
    CONSTRAINT fk_attendance_window_finalizer FOREIGN KEY (finalized_by) REFERENCES users (id),
    INDEX ix_attendance_window_industry (industry_id, status, updated_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE attendance_qr_tokens (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    token_digest CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    token_type VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    industry_id BIGINT NOT NULL,
    session_id BIGINT NOT NULL,
    booking_id BIGINT NULL,
    student_user_id BIGINT NULL,
    issued_by BIGINT NOT NULL,
    issued_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    expires_at DATETIME(6) NOT NULL,
    revoked_at DATETIME(6) NULL,
    revoked_by BIGINT NULL,
    CONSTRAINT uq_attendance_qr_digest UNIQUE (token_digest),
    CONSTRAINT ck_attendance_qr_type CHECK (token_type IN ('SESSION_QR', 'PARTICIPANT_QR')),
    CONSTRAINT ck_attendance_qr_binding CHECK (
        (token_type = 'SESSION_QR' AND booking_id IS NULL AND student_user_id IS NULL)
        OR (token_type = 'PARTICIPANT_QR' AND booking_id IS NOT NULL AND student_user_id IS NOT NULL)
    ),
    CONSTRAINT fk_attendance_qr_industry FOREIGN KEY (industry_id) REFERENCES organizations (id),
    CONSTRAINT fk_attendance_qr_session FOREIGN KEY (session_id) REFERENCES exposure_sessions (id),
    CONSTRAINT fk_attendance_qr_booking FOREIGN KEY (booking_id) REFERENCES bookings (id),
    CONSTRAINT fk_attendance_qr_student FOREIGN KEY (student_user_id) REFERENCES users (id),
    CONSTRAINT fk_attendance_qr_issuer FOREIGN KEY (issued_by) REFERENCES users (id),
    CONSTRAINT fk_attendance_qr_revoker FOREIGN KEY (revoked_by) REFERENCES users (id),
    INDEX ix_attendance_qr_session (session_id, token_type, revoked_at, expires_at),
    INDEX ix_attendance_qr_student (student_user_id, session_id, revoked_at, expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE attendance_records (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    booking_participant_id BIGINT NOT NULL,
    booking_id BIGINT NOT NULL,
    session_id BIGINT NOT NULL,
    industry_id BIGINT NOT NULL,
    college_id BIGINT NOT NULL,
    student_user_id BIGINT NOT NULL,
    status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'EXPECTED',
    method_used VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NULL,
    qr_token_id BIGINT NULL,
    check_in_at DATETIME(6) NULL,
    check_out_at DATETIME(6) NULL,
    verified_at DATETIME(6) NULL,
    verified_by BIGINT NULL,
    correction_status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NULL,
    correction_reason VARCHAR(500) NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
        ON UPDATE CURRENT_TIMESTAMP(6),
    CONSTRAINT uq_attendance_participant UNIQUE (booking_participant_id),
    CONSTRAINT uq_attendance_session_student UNIQUE (session_id, student_user_id),
    CONSTRAINT ck_attendance_status CHECK (status IN ('EXPECTED', 'CHECKED_IN', 'CHECKED_OUT', 'VERIFIED', 'ABSENT')),
    CONSTRAINT ck_attendance_method CHECK (method_used IS NULL OR method_used IN ('SESSION_QR', 'PARTICIPANT_QR', 'MANUAL')),
    CONSTRAINT ck_attendance_correction_status CHECK (
        correction_status IS NULL OR correction_status IN ('REQUESTED', 'APPROVED', 'REJECTED')
    ),
    CONSTRAINT fk_attendance_booking_participant FOREIGN KEY (booking_participant_id) REFERENCES booking_participants (id),
    CONSTRAINT fk_attendance_booking FOREIGN KEY (booking_id) REFERENCES bookings (id),
    CONSTRAINT fk_attendance_session FOREIGN KEY (session_id) REFERENCES exposure_sessions (id),
    CONSTRAINT fk_attendance_industry FOREIGN KEY (industry_id) REFERENCES organizations (id),
    CONSTRAINT fk_attendance_student_reg FOREIGN KEY (college_id, student_user_id)
        REFERENCES account_registrations (organization_id, user_id),
    CONSTRAINT fk_attendance_qr_token FOREIGN KEY (qr_token_id) REFERENCES attendance_qr_tokens (id),
    CONSTRAINT fk_attendance_verifier FOREIGN KEY (verified_by) REFERENCES users (id),
    INDEX ix_attendance_session (session_id, status, id),
    INDEX ix_attendance_college (college_id, status, session_id, id),
    INDEX ix_attendance_student (student_user_id, status, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE attendance_audit_events (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    attendance_record_id BIGINT NULL,
    session_id BIGINT NOT NULL,
    booking_id BIGINT NOT NULL,
    student_user_id BIGINT NOT NULL,
    actor_id BIGINT NOT NULL,
    event_type VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    previous_status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NULL,
    new_status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    method_used VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NULL,
    reason VARCHAR(500) NULL,
    occurred_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT ck_attendance_audit_new CHECK (new_status IN ('EXPECTED', 'CHECKED_IN', 'CHECKED_OUT', 'VERIFIED', 'ABSENT')),
    CONSTRAINT fk_attendance_audit_record FOREIGN KEY (attendance_record_id) REFERENCES attendance_records (id),
    CONSTRAINT fk_attendance_audit_session FOREIGN KEY (session_id) REFERENCES exposure_sessions (id),
    CONSTRAINT fk_attendance_audit_booking FOREIGN KEY (booking_id) REFERENCES bookings (id),
    CONSTRAINT fk_attendance_audit_student FOREIGN KEY (student_user_id) REFERENCES users (id),
    CONSTRAINT fk_attendance_audit_actor FOREIGN KEY (actor_id) REFERENCES users (id),
    INDEX ix_attendance_audit_session (session_id, id),
    INDEX ix_attendance_audit_record (attendance_record_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
