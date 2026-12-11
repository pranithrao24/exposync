CREATE TABLE industry_profiles (
    industry_id BIGINT NOT NULL PRIMARY KEY,
    industry_type VARCHAR(120) NULL,
    description VARCHAR(1000) NULL,
    address VARCHAR(500) NULL,
    contact_email VARCHAR(254) NULL,
    contact_phone VARCHAR(40) NULL,
    website VARCHAR(255) NULL,
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
        ON UPDATE CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_industry_profile_organization FOREIGN KEY (industry_id) REFERENCES organizations (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO industry_profiles (industry_id)
SELECT id FROM organizations WHERE kind = 'INDUSTRY';

CREATE TABLE industry_staff (
    industry_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    role_code VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    granted_by BIGINT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
        ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (industry_id, user_id, role_code),
    CONSTRAINT ck_industry_staff_role CHECK (role_code IN ('INDUSTRY_SUPERVISOR', 'INDUSTRY_MENTOR')),
    CONSTRAINT fk_industry_staff_registration FOREIGN KEY (industry_id, user_id)
        REFERENCES account_registrations (organization_id, user_id),
    CONSTRAINT fk_industry_staff_role FOREIGN KEY (role_code) REFERENCES roles (code),
    CONSTRAINT fk_industry_staff_grantor FOREIGN KEY (granted_by) REFERENCES users (id),
    INDEX ix_industry_staff_scope (industry_id, role_code, is_active, user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO industry_staff (industry_id, user_id, role_code)
SELECT a.organization_id, a.user_id, r.code
FROM account_registrations a
JOIN organizations o ON o.id = a.organization_id AND o.kind = 'INDUSTRY'
JOIN user_roles ur ON ur.user_id = a.user_id
JOIN roles r ON r.id = ur.role_id
WHERE r.code IN ('INDUSTRY_SUPERVISOR', 'INDUSTRY_MENTOR');

CREATE TABLE industry_staff_invitations (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    industry_id BIGINT NOT NULL,
    invited_by BIGINT NOT NULL,
    display_name VARCHAR(120) NOT NULL,
    email_normalized VARCHAR(254) COLLATE utf8mb4_0900_bin NOT NULL,
    pending_email VARCHAR(254) COLLATE utf8mb4_0900_bin NULL,
    role_code VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    token_digest CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    expires_at DATETIME(6) NOT NULL,
    accepted_at DATETIME(6) NULL,
    revoked_at DATETIME(6) NULL,
    CONSTRAINT uq_industry_invitation_pending_email UNIQUE (pending_email),
    CONSTRAINT uq_industry_invitation_token UNIQUE (token_digest),
    CONSTRAINT ck_industry_invitation_role CHECK (role_code IN ('INDUSTRY_SUPERVISOR', 'INDUSTRY_MENTOR')),
    CONSTRAINT fk_industry_invitation_organization FOREIGN KEY (industry_id) REFERENCES organizations (id),
    CONSTRAINT fk_industry_invitation_actor FOREIGN KEY (invited_by) REFERENCES users (id),
    INDEX ix_industry_invitation_status (industry_id, accepted_at, revoked_at, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE industry_audit_events (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    industry_id BIGINT NOT NULL,
    actor_id BIGINT NOT NULL,
    action VARCHAR(48) NOT NULL,
    target_type VARCHAR(32) NOT NULL,
    target_id BIGINT NOT NULL,
    details VARCHAR(500) NULL,
    occurred_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_industry_audit_organization FOREIGN KEY (industry_id) REFERENCES organizations (id),
    CONSTRAINT fk_industry_audit_actor FOREIGN KEY (actor_id) REFERENCES users (id),
    INDEX ix_industry_audit_recent (industry_id, occurred_at, id),
    INDEX ix_industry_audit_target (industry_id, target_type, target_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
