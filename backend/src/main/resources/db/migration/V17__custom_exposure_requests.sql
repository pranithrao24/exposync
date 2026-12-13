CREATE TABLE custom_exposure_requests (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    college_id BIGINT NOT NULL,
    department_id BIGINT NULL,
    department_name VARCHAR(120) NOT NULL,
    industry_id BIGINT NOT NULL,
    created_by_user_id BIGINT NOT NULL,
    title VARCHAR(160) NOT NULL,
    exposure_type VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    description VARCHAR(2000) NULL,
    learning_objectives VARCHAR(1500) NOT NULL,
    participant_count INT NOT NULL,
    preferred_start_date DATE NOT NULL,
    preferred_end_date DATE NOT NULL,
    special_requirements VARCHAR(1000) NULL,
    additional_notes VARCHAR(1000) NULL,
    status VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'DRAFT',
    reviewed_by_user_id BIGINT NULL,
    reviewer_remarks VARCHAR(500) NULL,
    reviewed_at DATETIME(6) NULL,
    proposed_start_at DATETIME(6) NULL,
    proposed_end_at DATETIME(6) NULL,
    proposed_delivery_mode VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NULL,
    proposed_location VARCHAR(255) NULL,
    proposed_capacity INT NULL,
    proposed_pricing_type VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NULL,
    proposed_price DECIMAL(10, 2) NULL,
    proposed_currency CHAR(3) CHARACTER SET ascii COLLATE ascii_bin NULL,
    schedule_proposal_notes VARCHAR(500) NULL,
    schedule_proposed_by_user_id BIGINT NULL,
    schedule_proposed_at DATETIME(6) NULL,
    college_schedule_response VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NULL,
    college_schedule_remarks VARCHAR(500) NULL,
    college_schedule_responded_at DATETIME(6) NULL,
    resulting_opportunity_id BIGINT NULL,
    resulting_session_id BIGINT NULL,
    scheduled_at DATETIME(6) NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
        ON UPDATE CURRENT_TIMESTAMP(6),
    CONSTRAINT ck_custom_req_exposure_type CHECK (exposure_type IN (
        'INDUSTRIAL_VISIT',
        'PRACTICAL_TRAINING',
        'PROFESSIONAL_SHADOWING',
        'LIVE_INDUSTRY_PROJECT',
        'SUPERVISED_EQUIPMENT_USAGE'
    )),
    CONSTRAINT ck_custom_req_participants CHECK (participant_count >= 1 AND participant_count <= 500),
    CONSTRAINT ck_custom_req_dates CHECK (preferred_end_date >= preferred_start_date),
    CONSTRAINT ck_custom_req_status CHECK (status IN (
        'DRAFT',
        'SUBMITTED',
        'UNDER_REVIEW',
        'APPROVED',
        'REJECTED',
        'SCHEDULED',
        'WITHDRAWN',
        'CANCELLED'
    )),
    CONSTRAINT ck_custom_req_delivery CHECK (
        proposed_delivery_mode IS NULL OR proposed_delivery_mode IN ('ON_SITE', 'HYBRID', 'REMOTE')
    ),
    CONSTRAINT ck_custom_req_capacity CHECK (
        proposed_capacity IS NULL OR (proposed_capacity >= 1 AND proposed_capacity <= 5000)
    ),
    CONSTRAINT ck_custom_req_pricing CHECK (
        proposed_pricing_type IS NULL OR proposed_pricing_type IN ('FREE', 'PAID')
    ),
    CONSTRAINT ck_custom_req_price CHECK (proposed_price IS NULL OR proposed_price >= 0.00),
    CONSTRAINT ck_custom_req_schedule_dates CHECK (
        proposed_start_at IS NULL OR proposed_end_at IS NULL OR proposed_end_at > proposed_start_at
    ),
    CONSTRAINT ck_custom_req_college_sched_resp CHECK (
        college_schedule_response IS NULL OR college_schedule_response IN ('PENDING', 'ACCEPTED', 'DECLINED')
    ),
    CONSTRAINT uq_custom_req_session UNIQUE (resulting_session_id),
    CONSTRAINT fk_custom_req_college_creator FOREIGN KEY (college_id, created_by_user_id)
        REFERENCES account_registrations (organization_id, user_id),
    CONSTRAINT fk_custom_req_dept FOREIGN KEY (college_id, department_id)
        REFERENCES college_departments (college_id, id),
    CONSTRAINT fk_custom_req_industry FOREIGN KEY (industry_id) REFERENCES organizations (id),
    CONSTRAINT fk_custom_req_reviewer FOREIGN KEY (reviewed_by_user_id) REFERENCES users (id),
    CONSTRAINT fk_custom_req_proposer FOREIGN KEY (schedule_proposed_by_user_id) REFERENCES users (id),
    CONSTRAINT fk_custom_req_opp FOREIGN KEY (resulting_opportunity_id) REFERENCES industry_opportunities (id),
    CONSTRAINT fk_custom_req_sess FOREIGN KEY (resulting_session_id) REFERENCES exposure_sessions (id),
    INDEX ix_custom_req_college (college_id, department_id, status, created_at, id),
    INDEX ix_custom_req_industry (industry_id, status, created_at, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE custom_request_status_history (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    custom_request_id BIGINT NOT NULL,
    actor_id BIGINT NOT NULL,
    from_status VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NULL,
    to_status VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    event_type VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    remarks VARCHAR(500) NULL,
    occurred_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_custom_req_hist_req FOREIGN KEY (custom_request_id) REFERENCES custom_exposure_requests (id),
    CONSTRAINT fk_custom_req_hist_actor FOREIGN KEY (actor_id) REFERENCES users (id),
    INDEX ix_custom_req_hist_req (custom_request_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
