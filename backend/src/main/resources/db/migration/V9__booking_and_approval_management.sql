CREATE TABLE participation_requests (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    opportunity_id BIGINT NOT NULL,
    session_id BIGINT NULL,
    industry_id BIGINT NOT NULL,
    college_id BIGINT NOT NULL,
    student_user_id BIGINT NOT NULL,
    reason VARCHAR(1000) NOT NULL,
    learning_objectives VARCHAR(1500) NOT NULL,
    additional_notes VARCHAR(1000) NULL,
    eligibility_confirmed BOOLEAN NOT NULL DEFAULT FALSE,
    safety_acknowledged BOOLEAN NOT NULL DEFAULT FALSE,
    status VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'SUBMITTED',
    active_dedupe_key VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin
        GENERATED ALWAYS AS (
            CASE WHEN status IN ('SUBMITTED', 'UNDER_REVIEW', 'NOMINATED', 'APPROVED')
                 THEN CONCAT(student_user_id, ':', opportunity_id, ':', COALESCE(session_id, 0))
                 ELSE NULL END
        ) STORED,
    reviewer_id BIGINT NULL,
    reviewer_remarks VARCHAR(500) NULL,
    reviewed_at DATETIME(6) NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
        ON UPDATE CURRENT_TIMESTAMP(6),
    CONSTRAINT ck_participation_status CHECK (status IN (
        'SUBMITTED', 'UNDER_REVIEW', 'NOMINATED', 'APPROVED', 'REJECTED', 'WITHDRAWN'
    )),
    CONSTRAINT uq_participation_active_request UNIQUE (active_dedupe_key),
    CONSTRAINT fk_participation_opportunity FOREIGN KEY (opportunity_id) REFERENCES industry_opportunities (id),
    CONSTRAINT fk_participation_session FOREIGN KEY (session_id) REFERENCES exposure_sessions (id),
    CONSTRAINT fk_participation_industry FOREIGN KEY (industry_id) REFERENCES organizations (id),
    CONSTRAINT fk_participation_student_registration FOREIGN KEY (college_id, student_user_id)
        REFERENCES account_registrations (organization_id, user_id),
    CONSTRAINT fk_participation_reviewer FOREIGN KEY (reviewer_id) REFERENCES users (id),
    INDEX ix_participation_student (student_user_id, status, created_at, id),
    INDEX ix_participation_college (college_id, status, created_at, id),
    INDEX ix_participation_industry (industry_id, status, created_at, id),
    INDEX ix_participation_session (session_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE bookings (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    booking_reference VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    opportunity_id BIGINT NOT NULL,
    session_id BIGINT NOT NULL,
    industry_id BIGINT NOT NULL,
    college_id BIGINT NOT NULL,
    department_id BIGINT NULL,
    department_name VARCHAR(120) NOT NULL,
    created_by_user_id BIGINT NOT NULL,
    approved_participation_request_id BIGINT NULL,
    participant_count INT NOT NULL,
    pricing_type VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    per_participant_fee DECIMAL(10, 2) NOT NULL DEFAULT 0.00,
    total_amount DECIMAL(12, 2) NOT NULL DEFAULT 0.00,
    currency CHAR(3) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'INR',
    booking_status VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'REQUESTED',
    payment_status VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'NOT_REQUIRED',
    additional_requirements VARCHAR(1000) NULL,
    decision_by_user_id BIGINT NULL,
    decision_reason VARCHAR(500) NULL,
    decision_at DATETIME(6) NULL,
    seats_reserved BOOLEAN NOT NULL DEFAULT TRUE,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
        ON UPDATE CURRENT_TIMESTAMP(6),
    CONSTRAINT uq_booking_reference UNIQUE (booking_reference),
    CONSTRAINT ck_booking_participants CHECK (participant_count >= 1 AND participant_count <= 500),
    CONSTRAINT ck_booking_pricing_type CHECK (pricing_type IN ('FREE', 'PAID')),
    CONSTRAINT ck_booking_amounts CHECK (per_participant_fee >= 0.00 AND total_amount >= 0.00),
    CONSTRAINT ck_booking_status CHECK (booking_status IN (
        'DRAFT', 'REQUESTED', 'APPROVED', 'CONFIRMED', 'COMPLETED', 'REJECTED', 'EXPIRED', 'CANCELLED'
    )),
    CONSTRAINT ck_booking_payment_status CHECK (payment_status IN (
        'NOT_REQUIRED', 'PENDING', 'INITIATED', 'SUCCEEDED', 'FAILED', 'REFUNDED'
    )),
    CONSTRAINT fk_booking_opportunity FOREIGN KEY (opportunity_id) REFERENCES industry_opportunities (id),
    CONSTRAINT fk_booking_session FOREIGN KEY (session_id) REFERENCES exposure_sessions (id),
    CONSTRAINT fk_booking_industry FOREIGN KEY (industry_id) REFERENCES organizations (id),
    CONSTRAINT fk_booking_college_creator FOREIGN KEY (college_id, created_by_user_id)
        REFERENCES account_registrations (organization_id, user_id),
    CONSTRAINT fk_booking_department FOREIGN KEY (college_id, department_id)
        REFERENCES college_departments (college_id, id),
    CONSTRAINT fk_booking_participation_request FOREIGN KEY (approved_participation_request_id)
        REFERENCES participation_requests (id),
    CONSTRAINT fk_booking_decision_actor FOREIGN KEY (decision_by_user_id) REFERENCES users (id),
    INDEX ix_booking_college (college_id, booking_status, created_at, id),
    INDEX ix_booking_industry (industry_id, booking_status, created_at, id),
    INDEX ix_booking_session (session_id, booking_status, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE booking_participants (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    booking_id BIGINT NOT NULL,
    session_id BIGINT NOT NULL,
    college_id BIGINT NOT NULL,
    student_user_id BIGINT NOT NULL,
    participation_request_id BIGINT NULL,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    active_allocation_key VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin
        GENERATED ALWAYS AS (
            CASE WHEN is_active = TRUE
                 THEN CONCAT(session_id, ':', student_user_id)
                 ELSE NULL END
        ) STORED,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT uq_booking_participant UNIQUE (booking_id, student_user_id),
    CONSTRAINT uq_active_session_student UNIQUE (active_allocation_key),
    CONSTRAINT fk_booking_participant_booking FOREIGN KEY (booking_id) REFERENCES bookings (id),
    CONSTRAINT fk_booking_participant_session FOREIGN KEY (session_id) REFERENCES exposure_sessions (id),
    CONSTRAINT fk_booking_participant_registration FOREIGN KEY (college_id, student_user_id)
        REFERENCES account_registrations (organization_id, user_id),
    CONSTRAINT fk_booking_participant_request FOREIGN KEY (participation_request_id)
        REFERENCES participation_requests (id),
    INDEX ix_booking_participant_student (student_user_id, is_active, booking_id),
    INDEX ix_booking_participant_session (session_id, is_active, student_user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE booking_status_history (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    booking_id BIGINT NOT NULL,
    actor_id BIGINT NOT NULL,
    from_status VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NULL,
    to_status VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    reason VARCHAR(500) NULL,
    occurred_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT ck_booking_history_to_status CHECK (to_status IN (
        'DRAFT', 'REQUESTED', 'APPROVED', 'CONFIRMED', 'COMPLETED', 'REJECTED', 'EXPIRED', 'CANCELLED'
    )),
    CONSTRAINT fk_booking_history_booking FOREIGN KEY (booking_id) REFERENCES bookings (id),
    CONSTRAINT fk_booking_history_actor FOREIGN KEY (actor_id) REFERENCES users (id),
    INDEX ix_booking_history_booking (booking_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
