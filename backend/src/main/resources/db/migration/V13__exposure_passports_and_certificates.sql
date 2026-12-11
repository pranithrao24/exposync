CREATE TABLE exposure_passports (
    student_user_id BIGINT NOT NULL PRIMARY KEY,
    college_id BIGINT NOT NULL,
    public_recipient_name_consent BOOLEAN NOT NULL DEFAULT FALSE,
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
        ON UPDATE CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_passport_student_reg FOREIGN KEY (college_id, student_user_id)
        REFERENCES account_registrations (organization_id, user_id),
    INDEX ix_passport_college (college_id, student_user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE certificates (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    serial_number VARCHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    verification_token VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    verification_token_digest CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    booking_participant_id BIGINT NOT NULL,
    active_lock_participant_id BIGINT
        GENERATED ALWAYS AS (
            CASE WHEN status IN ('ISSUED', 'REISSUED') THEN booking_participant_id ELSE NULL END
        ) STORED,
    booking_id BIGINT NOT NULL,
    opportunity_id BIGINT NOT NULL,
    session_id BIGINT NOT NULL,
    attendance_record_id BIGINT NOT NULL,
    assessment_id BIGINT NOT NULL,
    assessment_review_id BIGINT NOT NULL,
    college_id BIGINT NOT NULL,
    department_id BIGINT NULL,
    industry_id BIGINT NOT NULL,
    student_user_id BIGINT NOT NULL,
    issued_by_user_id BIGINT NOT NULL,
    source VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'GENERATED',
    status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'ISSUED',
    template_version VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'EXP-PDF-V1',
    title VARCHAR(160) NOT NULL,
    student_name_snapshot VARCHAR(160) NOT NULL,
    college_name_snapshot VARCHAR(160) NOT NULL,
    department_name_snapshot VARCHAR(120) NULL,
    industry_name_snapshot VARCHAR(160) NOT NULL,
    opportunity_title_snapshot VARCHAR(160) NOT NULL,
    exposure_type_snapshot VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    session_title_snapshot VARCHAR(120) NOT NULL,
    session_start_at_snapshot DATETIME(6) NOT NULL,
    session_end_at_snapshot DATETIME(6) NOT NULL,
    completion_date_snapshot DATETIME(6) NOT NULL,
    scheduled_duration_minutes INT NOT NULL,
    verified_duration_minutes INT NULL,
    assessment_version_snapshot INT NOT NULL,
    overall_score_snapshot DECIMAL(4, 2) NOT NULL,
    overall_percentage_snapshot DECIMAL(5, 2) NOT NULL,
    grade_snapshot VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    skills_summary_snapshot VARCHAR(1000) NULL,
    notes VARCHAR(500) NULL,
    issued_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    expires_at DATETIME(6) NULL,
    revoked_at DATETIME(6) NULL,
    revoked_by_user_id BIGINT NULL,
    revocation_reason VARCHAR(500) NULL,
    replaces_certificate_id BIGINT NULL,
    CONSTRAINT uq_cert_serial UNIQUE (serial_number),
    CONSTRAINT uq_cert_token_digest UNIQUE (verification_token_digest),
    CONSTRAINT uq_cert_active_participant UNIQUE (active_lock_participant_id),
    CONSTRAINT ck_cert_source CHECK (source IN ('GENERATED')),
    CONSTRAINT ck_cert_status CHECK (status IN ('ISSUED', 'REISSUED', 'REVOKED', 'EXPIRED')),
    CONSTRAINT ck_cert_durations CHECK (
        scheduled_duration_minutes >= 1
        AND (verified_duration_minutes IS NULL OR verified_duration_minutes >= 0)
    ),
    CONSTRAINT ck_cert_revoked_meta CHECK (
        (status <> 'REVOKED' AND revoked_at IS NULL)
        OR (status = 'REVOKED' AND revoked_at IS NOT NULL AND revoked_by_user_id IS NOT NULL AND revocation_reason IS NOT NULL)
    ),
    CONSTRAINT fk_cert_participant FOREIGN KEY (booking_participant_id) REFERENCES booking_participants (id),
    CONSTRAINT fk_cert_booking FOREIGN KEY (booking_id) REFERENCES bookings (id),
    CONSTRAINT fk_cert_opportunity FOREIGN KEY (opportunity_id) REFERENCES industry_opportunities (id),
    CONSTRAINT fk_cert_session FOREIGN KEY (session_id) REFERENCES exposure_sessions (id),
    CONSTRAINT fk_cert_attendance FOREIGN KEY (attendance_record_id) REFERENCES attendance_records (id),
    CONSTRAINT fk_cert_assessment FOREIGN KEY (assessment_id) REFERENCES assessments (id),
    CONSTRAINT fk_cert_review FOREIGN KEY (assessment_review_id) REFERENCES assessment_reviews (id),
    CONSTRAINT fk_cert_college FOREIGN KEY (college_id) REFERENCES organizations (id),
    CONSTRAINT fk_cert_industry FOREIGN KEY (industry_id) REFERENCES organizations (id),
    CONSTRAINT fk_cert_student_reg FOREIGN KEY (college_id, student_user_id)
        REFERENCES account_registrations (organization_id, user_id),
    CONSTRAINT fk_cert_issuer FOREIGN KEY (issued_by_user_id) REFERENCES users (id),
    CONSTRAINT fk_cert_revoker FOREIGN KEY (revoked_by_user_id) REFERENCES users (id),
    CONSTRAINT fk_cert_replaces FOREIGN KEY (replaces_certificate_id) REFERENCES certificates (id),
    INDEX ix_cert_student (student_user_id, status, issued_at, id),
    INDEX ix_cert_industry (industry_id, status, issued_at, id),
    INDEX ix_cert_college (college_id, department_id, status, issued_at, id),
    INDEX ix_cert_session (session_id, status, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE credential_audit_events (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    certificate_id BIGINT NULL,
    student_user_id BIGINT NOT NULL,
    actor_id BIGINT NOT NULL,
    event_type VARCHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    previous_status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NULL,
    new_status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NULL,
    details VARCHAR(500) NULL,
    occurred_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_cred_audit_cert FOREIGN KEY (certificate_id) REFERENCES certificates (id),
    CONSTRAINT fk_cred_audit_student FOREIGN KEY (student_user_id) REFERENCES users (id),
    CONSTRAINT fk_cred_audit_actor FOREIGN KEY (actor_id) REFERENCES users (id),
    INDEX ix_cred_audit_cert (certificate_id, id),
    INDEX ix_cred_audit_student (student_user_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
