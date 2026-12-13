CREATE TABLE industry_projects (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    industry_id BIGINT NOT NULL,
    created_by BIGINT NOT NULL,
    opportunity_id BIGINT NULL,
    exposure_type VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'LIVE_INDUSTRY_PROJECT',
    title VARCHAR(160) NOT NULL,
    description VARCHAR(2000) NOT NULL,
    mode VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'INDIVIDUAL',
    team_name VARCHAR(120) NULL,
    mentor_user_id BIGINT NULL,
    objectives VARCHAR(1500) NOT NULL,
    requirements VARCHAR(1500) NULL,
    submission_instructions VARCHAR(1000) NULL,
    capacity INT NOT NULL DEFAULT 1,
    enrolled_count INT NOT NULL DEFAULT 0,
    start_date DATE NOT NULL,
    deadline DATE NOT NULL,
    progress_percent INT NOT NULL DEFAULT 0,
    status VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'DRAFT',
    published_at DATETIME(6) NULL,
    completed_at DATETIME(6) NULL,
    completion_reason VARCHAR(500) NULL,
    closed_at DATETIME(6) NULL,
    closure_reason VARCHAR(500) NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
        ON UPDATE CURRENT_TIMESTAMP(6),
    CONSTRAINT ck_project_exposure_type CHECK (exposure_type IN (
        'INDUSTRIAL_VISIT',
        'PRACTICAL_TRAINING',
        'PROFESSIONAL_SHADOWING',
        'LIVE_INDUSTRY_PROJECT',
        'SUPERVISED_EQUIPMENT_USAGE'
    )),
    CONSTRAINT ck_project_mode CHECK (mode IN ('INDIVIDUAL', 'TEAM')),
    CONSTRAINT ck_project_capacity CHECK (
        capacity >= 1 AND capacity <= 500 AND enrolled_count >= 0 AND enrolled_count <= capacity
    ),
    CONSTRAINT ck_project_dates CHECK (deadline >= start_date),
    CONSTRAINT ck_project_progress CHECK (progress_percent >= 0 AND progress_percent <= 100),
    CONSTRAINT ck_project_status CHECK (status IN (
        'DRAFT',
        'ACTIVE',
        'IN_REVIEW',
        'REVISION_REQUESTED',
        'COMPLETED',
        'ARCHIVED',
        'CANCELLED'
    )),
    CONSTRAINT fk_project_industry FOREIGN KEY (industry_id) REFERENCES organizations (id),
    CONSTRAINT fk_project_creator FOREIGN KEY (created_by) REFERENCES users (id),
    CONSTRAINT fk_project_opportunity FOREIGN KEY (opportunity_id) REFERENCES industry_opportunities (id),
    CONSTRAINT fk_project_mentor FOREIGN KEY (mentor_user_id) REFERENCES users (id),
    INDEX ix_project_industry_status (industry_id, status, deadline, id),
    INDEX ix_project_mentor_status (mentor_user_id, status, deadline, id),
    INDEX ix_project_discovery (status, exposure_type, deadline, id),
    INDEX ix_project_opportunity (opportunity_id, status, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE project_milestones (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    project_id BIGINT NOT NULL,
    sequence_no INT NOT NULL,
    title VARCHAR(160) NOT NULL,
    description VARCHAR(1000) NULL,
    due_date DATE NULL,
    status VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'PENDING',
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
        ON UPDATE CURRENT_TIMESTAMP(6),
    CONSTRAINT ck_milestone_sequence CHECK (sequence_no >= 1),
    CONSTRAINT ck_milestone_status CHECK (status IN ('PENDING', 'SUBMITTED', 'REVISION_REQUESTED', 'APPROVED')),
    CONSTRAINT uq_project_milestone_seq UNIQUE (project_id, sequence_no),
    CONSTRAINT fk_milestone_project FOREIGN KEY (project_id) REFERENCES industry_projects (id),
    INDEX ix_milestone_project (project_id, sequence_no, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE project_participation_requests (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    project_id BIGINT NOT NULL,
    industry_id BIGINT NOT NULL,
    college_id BIGINT NOT NULL,
    department_id BIGINT NULL,
    student_user_id BIGINT NOT NULL,
    booking_id BIGINT NULL,
    motivation VARCHAR(1000) NOT NULL,
    preferred_team_name VARCHAR(120) NULL,
    status VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'SUBMITTED',
    active_dedupe_key VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin
        GENERATED ALWAYS AS (
            CASE WHEN status IN ('SUBMITTED', 'NOMINATED', 'APPROVED')
                 THEN CONCAT(project_id, ':', student_user_id)
                 ELSE NULL END
        ) STORED,
    reviewed_by BIGINT NULL,
    reviewer_remarks VARCHAR(500) NULL,
    reviewed_at DATETIME(6) NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
        ON UPDATE CURRENT_TIMESTAMP(6),
    CONSTRAINT ck_project_req_status CHECK (status IN ('SUBMITTED', 'NOMINATED', 'APPROVED', 'REJECTED', 'WITHDRAWN')),
    CONSTRAINT uq_project_req_active UNIQUE (active_dedupe_key),
    CONSTRAINT fk_project_req_project FOREIGN KEY (project_id) REFERENCES industry_projects (id),
    CONSTRAINT fk_project_req_industry FOREIGN KEY (industry_id) REFERENCES organizations (id),
    CONSTRAINT fk_project_req_student_reg FOREIGN KEY (college_id, student_user_id)
        REFERENCES account_registrations (organization_id, user_id),
    CONSTRAINT fk_project_req_dept FOREIGN KEY (college_id, department_id)
        REFERENCES college_departments (college_id, id),
    CONSTRAINT fk_project_req_booking FOREIGN KEY (booking_id) REFERENCES bookings (id),
    CONSTRAINT fk_project_req_reviewer FOREIGN KEY (reviewed_by) REFERENCES users (id),
    INDEX ix_project_req_college (college_id, department_id, status, created_at, id),
    INDEX ix_project_req_student (student_user_id, status, created_at, id),
    INDEX ix_project_req_project (project_id, status, created_at, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE project_participants (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    project_id BIGINT NOT NULL,
    industry_id BIGINT NOT NULL,
    college_id BIGINT NOT NULL,
    department_id BIGINT NULL,
    student_user_id BIGINT NOT NULL,
    participation_request_id BIGINT NULL,
    booking_id BIGINT NULL,
    team_name VARCHAR(120) NULL,
    assignment_status VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'ACTIVE',
    active_student_key VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin
        GENERATED ALWAYS AS (
            CASE WHEN assignment_status IN ('ACTIVE', 'COMPLETED')
                 THEN CONCAT(project_id, ':', student_user_id)
                 ELSE NULL END
        ) STORED,
    assigned_by BIGINT NOT NULL,
    assigned_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
        ON UPDATE CURRENT_TIMESTAMP(6),
    CONSTRAINT ck_project_part_status CHECK (assignment_status IN ('ACTIVE', 'REMOVED', 'COMPLETED')),
    CONSTRAINT uq_project_part_active UNIQUE (active_student_key),
    CONSTRAINT fk_project_part_project FOREIGN KEY (project_id) REFERENCES industry_projects (id),
    CONSTRAINT fk_project_part_industry FOREIGN KEY (industry_id) REFERENCES organizations (id),
    CONSTRAINT fk_project_part_student_reg FOREIGN KEY (college_id, student_user_id)
        REFERENCES account_registrations (organization_id, user_id),
    CONSTRAINT fk_project_part_dept FOREIGN KEY (college_id, department_id)
        REFERENCES college_departments (college_id, id),
    CONSTRAINT fk_project_part_request FOREIGN KEY (participation_request_id)
        REFERENCES project_participation_requests (id),
    CONSTRAINT fk_project_part_booking FOREIGN KEY (booking_id) REFERENCES bookings (id),
    CONSTRAINT fk_project_part_assignor FOREIGN KEY (assigned_by) REFERENCES users (id),
    INDEX ix_project_part_student (student_user_id, assignment_status, project_id),
    INDEX ix_project_part_college (college_id, department_id, assignment_status, project_id),
    INDEX ix_project_part_project (project_id, assignment_status, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE project_submissions (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    project_id BIGINT NOT NULL,
    milestone_id BIGINT NULL,
    participant_id BIGINT NOT NULL,
    submitted_by_user_id BIGINT NOT NULL,
    revision INT NOT NULL,
    text_content VARCHAR(5000) NULL,
    report_file_name VARCHAR(255) NULL,
    report_media_type VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL,
    report_size_bytes BIGINT NULL,
    report_sha256 CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL,
    report_content MEDIUMBLOB NULL,
    repository_url VARCHAR(500) NULL,
    demonstration_url VARCHAR(500) NULL,
    notes VARCHAR(1000) NULL,
    status VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'SUBMITTED',
    submitted_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    reviewed_by_user_id BIGINT NULL,
    reviewed_at DATETIME(6) NULL,
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
        ON UPDATE CURRENT_TIMESTAMP(6),
    CONSTRAINT ck_project_sub_revision CHECK (revision >= 1),
    CONSTRAINT ck_project_sub_file_size CHECK (
        report_size_bytes IS NULL OR (report_size_bytes > 0 AND report_size_bytes <= 2097152)
    ),
    CONSTRAINT ck_project_sub_status CHECK (status IN (
        'DRAFT', 'SUBMITTED', 'UNDER_REVIEW', 'REVISION_REQUESTED', 'APPROVED'
    )),
    CONSTRAINT uq_project_sub_rev UNIQUE (project_id, submitted_by_user_id, revision),
    CONSTRAINT fk_project_sub_project FOREIGN KEY (project_id) REFERENCES industry_projects (id),
    CONSTRAINT fk_project_sub_milestone FOREIGN KEY (milestone_id) REFERENCES project_milestones (id),
    CONSTRAINT fk_project_sub_participant FOREIGN KEY (participant_id) REFERENCES project_participants (id),
    CONSTRAINT fk_project_sub_user FOREIGN KEY (submitted_by_user_id) REFERENCES users (id),
    CONSTRAINT fk_project_sub_reviewer FOREIGN KEY (reviewed_by_user_id) REFERENCES users (id),
    INDEX ix_project_sub_project (project_id, submitted_at, id),
    INDEX ix_project_sub_milestone (milestone_id, status, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE project_feedback (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    project_id BIGINT NOT NULL,
    submission_id BIGINT NOT NULL,
    author_user_id BIGINT NOT NULL,
    author_role VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    comment VARCHAR(2000) NOT NULL,
    revision_requested BOOLEAN NOT NULL DEFAULT FALSE,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_project_fb_project FOREIGN KEY (project_id) REFERENCES industry_projects (id),
    CONSTRAINT fk_project_fb_submission FOREIGN KEY (submission_id) REFERENCES project_submissions (id),
    CONSTRAINT fk_project_fb_author FOREIGN KEY (author_user_id) REFERENCES users (id),
    INDEX ix_project_fb_project (project_id, created_at, id),
    INDEX ix_project_fb_submission (submission_id, created_at, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE project_audit_events (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    project_id BIGINT NOT NULL,
    actor_id BIGINT NOT NULL,
    action VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    details VARCHAR(500) NULL,
    occurred_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_project_audit_project FOREIGN KEY (project_id) REFERENCES industry_projects (id),
    CONSTRAINT fk_project_audit_actor FOREIGN KEY (actor_id) REFERENCES users (id),
    INDEX ix_project_audit_project (project_id, occurred_at, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
