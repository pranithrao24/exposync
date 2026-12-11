CREATE TABLE skills (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    code VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    name VARCHAR(100) NOT NULL,
    category VARCHAR(64) NULL,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT uq_skill_code UNIQUE (code),
    INDEX ix_skill_name (is_active, name, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO skills (code, name, category) VALUES
('TECHNICAL_EXECUTION', 'Technical Execution', 'Technical'),
('INDUSTRIAL_SAFETY', 'Industrial Safety Compliance', 'Safety'),
('EQUIPMENT_HANDLING', 'Supervised Equipment Handling', 'Operations'),
('QUALITY_DOCUMENTATION', 'Technical Documentation & Reporting', 'Quality'),
('TEAM_COMMUNICATION', 'Workplace Communication & Collaboration', 'Professional'),
('PROBLEM_SOLVING', 'Applied Problem Solving', 'Technical');

CREATE TABLE session_mentor_assignments (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    industry_id BIGINT NOT NULL,
    opportunity_id BIGINT NOT NULL,
    session_id BIGINT NOT NULL,
    mentor_user_id BIGINT NOT NULL,
    assigned_by BIGINT NOT NULL,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
        ON UPDATE CURRENT_TIMESTAMP(6),
    CONSTRAINT uq_session_mentor UNIQUE (session_id, mentor_user_id),
    CONSTRAINT fk_session_mentor_industry FOREIGN KEY (industry_id) REFERENCES organizations (id),
    CONSTRAINT fk_session_mentor_opp FOREIGN KEY (opportunity_id) REFERENCES industry_opportunities (id),
    CONSTRAINT fk_session_mentor_session FOREIGN KEY (session_id) REFERENCES exposure_sessions (id),
    CONSTRAINT fk_session_mentor_user FOREIGN KEY (mentor_user_id) REFERENCES users (id),
    CONSTRAINT fk_session_mentor_assigner FOREIGN KEY (assigned_by) REFERENCES users (id),
    INDEX ix_mentor_assignment_user (mentor_user_id, is_active, session_id),
    INDEX ix_mentor_assignment_session (session_id, is_active, mentor_user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE assessments (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    booking_participant_id BIGINT NOT NULL,
    booking_id BIGINT NOT NULL,
    opportunity_id BIGINT NOT NULL,
    session_id BIGINT NOT NULL,
    industry_id BIGINT NOT NULL,
    college_id BIGINT NOT NULL,
    student_user_id BIGINT NOT NULL,
    evaluator_user_id BIGINT NOT NULL,
    version INT NOT NULL DEFAULT 1,
    is_current_version BOOLEAN NOT NULL DEFAULT TRUE,
    active_lock_participant_id BIGINT
        GENERATED ALWAYS AS (
            CASE WHEN is_current_version = TRUE THEN booking_participant_id ELSE NULL END
        ) STORED,
    previous_version_id BIGINT NULL,
    status VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'DRAFT',
    results_published BOOLEAN NOT NULL DEFAULT FALSE,
    total_score INT NULL,
    max_total_score INT NOT NULL DEFAULT 30,
    overall_score DECIMAL(4, 2) NULL,
    overall_percentage DECIMAL(5, 2) NULL,
    grade VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NULL,
    mentor_feedback VARCHAR(1500) NULL,
    improvement_recommendations VARCHAR(1000) NULL,
    internal_notes VARCHAR(1000) NULL,
    submitted_by BIGINT NULL,
    submitted_at DATETIME(6) NULL,
    finalized_by BIGINT NULL,
    finalized_at DATETIME(6) NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
        ON UPDATE CURRENT_TIMESTAMP(6),
    CONSTRAINT uq_assessment_participant_version UNIQUE (booking_participant_id, version),
    CONSTRAINT uq_assessment_current_participant UNIQUE (active_lock_participant_id),
    CONSTRAINT ck_assessment_version CHECK (version >= 1),
    CONSTRAINT ck_assessment_status CHECK (status IN (
        'DRAFT', 'SUBMITTED', 'COLLEGE_REVIEW', 'APPROVED', 'RETURNED', 'REJECTED', 'PUBLISHED'
    )),
    CONSTRAINT ck_assessment_total CHECK (total_score IS NULL OR (total_score >= 1 AND total_score <= max_total_score)),
    CONSTRAINT ck_assessment_overall CHECK (overall_score IS NULL OR (overall_score >= 1.00 AND overall_score <= 5.00)),
    CONSTRAINT ck_assessment_pct CHECK (
        overall_percentage IS NULL OR (overall_percentage >= 0.00 AND overall_percentage <= 100.00)
    ),
    CONSTRAINT ck_assessment_published_flag CHECK (
        (results_published = FALSE AND status <> 'PUBLISHED')
        OR (results_published = TRUE AND status = 'PUBLISHED')
    ),
    CONSTRAINT fk_assessment_participant FOREIGN KEY (booking_participant_id) REFERENCES booking_participants (id),
    CONSTRAINT fk_assessment_booking FOREIGN KEY (booking_id) REFERENCES bookings (id),
    CONSTRAINT fk_assessment_opportunity FOREIGN KEY (opportunity_id) REFERENCES industry_opportunities (id),
    CONSTRAINT fk_assessment_session FOREIGN KEY (session_id) REFERENCES exposure_sessions (id),
    CONSTRAINT fk_assessment_industry FOREIGN KEY (industry_id) REFERENCES organizations (id),
    CONSTRAINT fk_assessment_student_reg FOREIGN KEY (college_id, student_user_id)
        REFERENCES account_registrations (organization_id, user_id),
    CONSTRAINT fk_assessment_evaluator FOREIGN KEY (evaluator_user_id) REFERENCES users (id),
    CONSTRAINT fk_assessment_prev_version FOREIGN KEY (previous_version_id) REFERENCES assessments (id),
    CONSTRAINT fk_assessment_submitter FOREIGN KEY (submitted_by) REFERENCES users (id),
    CONSTRAINT fk_assessment_finalizer FOREIGN KEY (finalized_by) REFERENCES users (id),
    INDEX ix_assessment_industry (industry_id, status, updated_at, id),
    INDEX ix_assessment_college (college_id, status, updated_at, id),
    INDEX ix_assessment_student (student_user_id, results_published, updated_at, id),
    INDEX ix_assessment_session (session_id, status, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE assessment_criterion_scores (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    assessment_id BIGINT NOT NULL,
    criterion_code VARCHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    criterion_label VARCHAR(120) NOT NULL,
    score TINYINT UNSIGNED NOT NULL,
    max_score TINYINT UNSIGNED NOT NULL DEFAULT 5,
    comment VARCHAR(500) NULL,
    CONSTRAINT uq_assessment_criterion UNIQUE (assessment_id, criterion_code),
    CONSTRAINT ck_assessment_criterion_code CHECK (criterion_code IN (
        'TECHNICAL_UNDERSTANDING',
        'PRACTICAL_PERFORMANCE',
        'PROFESSIONAL_BEHAVIOUR',
        'COMMUNICATION',
        'SAFETY_AWARENESS',
        'PARTICIPATION_ENGAGEMENT'
    )),
    CONSTRAINT ck_assessment_criterion_score CHECK (score >= 1 AND score <= 5 AND max_score = 5),
    CONSTRAINT fk_criterion_assessment FOREIGN KEY (assessment_id) REFERENCES assessments (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE assessment_skill_ratings (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    assessment_id BIGINT NOT NULL,
    skill_id BIGINT NOT NULL,
    skill_name VARCHAR(100) NOT NULL,
    rating TINYINT UNSIGNED NOT NULL,
    comment VARCHAR(500) NULL,
    CONSTRAINT uq_assessment_skill UNIQUE (assessment_id, skill_id),
    CONSTRAINT ck_assessment_skill_rating CHECK (rating >= 1 AND rating <= 5),
    CONSTRAINT fk_skill_rating_assessment FOREIGN KEY (assessment_id) REFERENCES assessments (id),
    CONSTRAINT fk_skill_rating_skill FOREIGN KEY (skill_id) REFERENCES skills (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE assessment_reviews (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    assessment_id BIGINT NOT NULL,
    college_id BIGINT NOT NULL,
    reviewer_user_id BIGINT NOT NULL,
    decision VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    rationale VARCHAR(1000) NOT NULL,
    reviewed_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT uq_assessment_review UNIQUE (assessment_id),
    CONSTRAINT ck_assessment_review_decision CHECK (decision IN ('APPROVED', 'RETURNED', 'REJECTED')),
    CONSTRAINT fk_review_assessment FOREIGN KEY (assessment_id) REFERENCES assessments (id),
    CONSTRAINT fk_review_college FOREIGN KEY (college_id) REFERENCES organizations (id),
    CONSTRAINT fk_review_reviewer FOREIGN KEY (reviewer_user_id) REFERENCES users (id),
    INDEX ix_review_college (college_id, decision, reviewed_at, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE assessment_audit_events (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    assessment_id BIGINT NOT NULL,
    booking_participant_id BIGINT NOT NULL,
    session_id BIGINT NOT NULL,
    student_user_id BIGINT NOT NULL,
    actor_id BIGINT NOT NULL,
    event_type VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    previous_status VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NULL,
    new_status VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    details VARCHAR(500) NULL,
    occurred_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT ck_assessment_audit_new CHECK (new_status IN (
        'DRAFT', 'SUBMITTED', 'COLLEGE_REVIEW', 'APPROVED', 'RETURNED', 'REJECTED', 'PUBLISHED'
    )),
    CONSTRAINT fk_assessment_audit_assessment FOREIGN KEY (assessment_id) REFERENCES assessments (id),
    CONSTRAINT fk_assessment_audit_participant FOREIGN KEY (booking_participant_id) REFERENCES booking_participants (id),
    CONSTRAINT fk_assessment_audit_session FOREIGN KEY (session_id) REFERENCES exposure_sessions (id),
    CONSTRAINT fk_assessment_audit_student FOREIGN KEY (student_user_id) REFERENCES users (id),
    CONSTRAINT fk_assessment_audit_actor FOREIGN KEY (actor_id) REFERENCES users (id),
    INDEX ix_assessment_audit_assessment (assessment_id, id),
    INDEX ix_assessment_audit_session (session_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
