CREATE TABLE student_emergency_contacts (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    student_user_id BIGINT NOT NULL,
    college_id BIGINT NOT NULL,
    contact_name VARCHAR(120) NOT NULL,
    relationship VARCHAR(80) NOT NULL,
    phone VARCHAR(40) NOT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
        ON UPDATE CURRENT_TIMESTAMP(6),
    CONSTRAINT uq_student_emergency_contact_student UNIQUE (student_user_id),
    CONSTRAINT fk_student_emergency_contact_registration FOREIGN KEY (college_id, student_user_id)
        REFERENCES account_registrations (organization_id, user_id),
    CONSTRAINT fk_student_emergency_contact_user FOREIGN KEY (student_user_id)
        REFERENCES users (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE student_safety_consents (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    student_user_id BIGINT NOT NULL,
    college_id BIGINT NOT NULL,
    policy_version VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    accepted BOOLEAN NOT NULL,
    accepted_at DATETIME(6) NULL,
    withdrawn_at DATETIME(6) NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
        ON UPDATE CURRENT_TIMESTAMP(6),
    CONSTRAINT ck_student_safety_consent_timestamps CHECK (
        (accepted = TRUE AND accepted_at IS NOT NULL AND withdrawn_at IS NULL)
        OR (accepted = FALSE AND accepted_at IS NULL AND withdrawn_at IS NOT NULL)
    ),
    CONSTRAINT uq_student_safety_consent_student_version UNIQUE (student_user_id, policy_version),
    CONSTRAINT fk_student_safety_consent_registration FOREIGN KEY (college_id, student_user_id)
        REFERENCES account_registrations (organization_id, user_id),
    CONSTRAINT fk_student_safety_consent_user FOREIGN KEY (student_user_id)
        REFERENCES users (id),
    INDEX ix_student_safety_consent_latest (student_user_id, updated_at, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE student_safety_consent_events (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    consent_id BIGINT NOT NULL,
    student_user_id BIGINT NOT NULL,
    college_id BIGINT NOT NULL,
    policy_version VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    accepted BOOLEAN NOT NULL,
    recorded_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_student_safety_consent_event_consent FOREIGN KEY (consent_id)
        REFERENCES student_safety_consents (id),
    CONSTRAINT fk_student_safety_consent_event_user FOREIGN KEY (student_user_id)
        REFERENCES users (id),
    INDEX ix_student_safety_consent_events_student (student_user_id, recorded_at, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
