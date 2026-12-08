CREATE TABLE organizations (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    kind VARCHAR(16) NOT NULL,
    name VARCHAR(160) NOT NULL,
    verified_at DATETIME(6) NULL,
    verified_by BIGINT NULL,
    CONSTRAINT ck_organization_kind CHECK (kind IN ('COLLEGE', 'INDUSTRY')),
    CONSTRAINT fk_organization_verifier FOREIGN KEY (verified_by) REFERENCES users (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE account_registrations (
    user_id BIGINT NOT NULL PRIMARY KEY,
    organization_id BIGINT NOT NULL,
    display_name VARCHAR(120) NOT NULL,
    verified_at DATETIME(6) NULL,
    verified_by BIGINT NULL,
    CONSTRAINT fk_registration_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT fk_registration_organization FOREIGN KEY (organization_id) REFERENCES organizations (id),
    CONSTRAINT fk_registration_verifier FOREIGN KEY (verified_by) REFERENCES users (id),
    INDEX ix_registration_org_pending (organization_id, verified_at, user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE auth_sessions (
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    expires_at DATETIME(6) NOT NULL,
    revoked_at DATETIME(6) NULL,
    CONSTRAINT fk_auth_session_user FOREIGN KEY (user_id) REFERENCES users (id),
    INDEX ix_auth_session_user (user_id, expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE auth_refresh_tokens (
    digest CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL PRIMARY KEY,
    session_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    used_at DATETIME(6) NULL,
    CONSTRAINT fk_refresh_session FOREIGN KEY (session_id) REFERENCES auth_sessions (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
