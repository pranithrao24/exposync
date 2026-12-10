ALTER TABLE account_registrations
    ADD UNIQUE KEY uq_registration_organization_user (organization_id, user_id);

CREATE TABLE college_profiles (
    college_id BIGINT NOT NULL PRIMARY KEY,
    address VARCHAR(500) NULL,
    contact_email VARCHAR(254) NULL,
    contact_phone VARCHAR(40) NULL,
    website VARCHAR(255) NULL,
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
        ON UPDATE CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_college_profile_organization FOREIGN KEY (college_id) REFERENCES organizations (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO college_profiles (college_id)
SELECT id FROM organizations WHERE kind = 'COLLEGE';

CREATE TABLE college_departments (
    id BIGINT NOT NULL AUTO_INCREMENT,
    college_id BIGINT NOT NULL,
    name VARCHAR(120) NOT NULL,
    normalized_name VARCHAR(120) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
        ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    CONSTRAINT uq_college_department_name UNIQUE (college_id, normalized_name),
    CONSTRAINT uq_college_department_id UNIQUE (college_id, id),
    CONSTRAINT fk_college_department_organization FOREIGN KEY (college_id) REFERENCES organizations (id),
    INDEX ix_college_department_active (college_id, is_active, name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE college_student_profiles (
    student_user_id BIGINT NOT NULL PRIMARY KEY,
    college_id BIGINT NOT NULL,
    department_id BIGINT NULL,
    roll_number VARCHAR(80) NULL,
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
        ON UPDATE CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_college_student_registration FOREIGN KEY (college_id, student_user_id)
        REFERENCES account_registrations (organization_id, user_id),
    CONSTRAINT fk_college_student_department FOREIGN KEY (college_id, department_id)
        REFERENCES college_departments (college_id, id),
    CONSTRAINT uq_college_student_roll_number UNIQUE (college_id, roll_number),
    INDEX ix_college_student_department (college_id, department_id, student_user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO college_student_profiles (student_user_id, college_id)
SELECT a.user_id, a.organization_id
FROM account_registrations a
JOIN organizations o ON o.id = a.organization_id AND o.kind = 'COLLEGE'
JOIN user_roles ur ON ur.user_id = a.user_id
JOIN roles r ON r.id = ur.role_id AND r.code = 'STUDENT';

CREATE TABLE college_faculty_coordinators (
    user_id BIGINT NOT NULL PRIMARY KEY,
    college_id BIGINT NOT NULL,
    department_id BIGINT NOT NULL,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
        ON UPDATE CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_college_coordinator_registration FOREIGN KEY (college_id, user_id)
        REFERENCES account_registrations (organization_id, user_id),
    CONSTRAINT fk_college_coordinator_department FOREIGN KEY (college_id, department_id)
        REFERENCES college_departments (college_id, id),
    CONSTRAINT fk_college_coordinator_user FOREIGN KEY (user_id) REFERENCES users (id),
    INDEX ix_college_coordinator_scope (college_id, department_id, is_active, user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE college_faculty_invitations (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    college_id BIGINT NOT NULL,
    department_id BIGINT NOT NULL,
    invited_by BIGINT NOT NULL,
    display_name VARCHAR(120) NOT NULL,
    email_normalized VARCHAR(254) COLLATE utf8mb4_0900_bin NOT NULL,
    pending_email VARCHAR(254) COLLATE utf8mb4_0900_bin NULL,
    token_digest CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    expires_at DATETIME(6) NOT NULL,
    accepted_at DATETIME(6) NULL,
    revoked_at DATETIME(6) NULL,
    CONSTRAINT uq_college_invitation_pending_email UNIQUE (pending_email),
    CONSTRAINT uq_college_invitation_token UNIQUE (token_digest),
    CONSTRAINT fk_college_invitation_department FOREIGN KEY (college_id, department_id)
        REFERENCES college_departments (college_id, id),
    CONSTRAINT fk_college_invitation_actor FOREIGN KEY (invited_by) REFERENCES users (id),
    INDEX ix_college_invitation_status (college_id, accepted_at, revoked_at, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE college_student_verification_reviews (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    college_id BIGINT NOT NULL,
    student_user_id BIGINT NOT NULL,
    reviewer_id BIGINT NOT NULL,
    decision VARCHAR(16) NOT NULL,
    reason VARCHAR(500) NULL,
    occurred_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT ck_college_student_review_decision CHECK (decision IN ('APPROVED', 'REJECTED')),
    CONSTRAINT ck_college_student_review_reason CHECK (decision <> 'REJECTED' OR reason IS NOT NULL),
    CONSTRAINT fk_college_review_registration FOREIGN KEY (college_id, student_user_id)
        REFERENCES account_registrations (organization_id, user_id),
    CONSTRAINT fk_college_review_reviewer FOREIGN KEY (reviewer_id) REFERENCES users (id),
    INDEX ix_college_review_student (college_id, student_user_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE college_audit_events (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    college_id BIGINT NOT NULL,
    actor_id BIGINT NOT NULL,
    action VARCHAR(48) NOT NULL,
    target_type VARCHAR(32) NOT NULL,
    target_id BIGINT NOT NULL,
    details VARCHAR(500) NULL,
    occurred_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_college_audit_organization FOREIGN KEY (college_id) REFERENCES organizations (id),
    CONSTRAINT fk_college_audit_actor FOREIGN KEY (actor_id) REFERENCES users (id),
    INDEX ix_college_audit_recent (college_id, occurred_at, id),
    INDEX ix_college_audit_target (college_id, target_type, target_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
