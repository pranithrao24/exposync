CREATE TABLE passport_share_links (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    student_user_id BIGINT NOT NULL,
    college_id BIGINT NOT NULL,
    token_digest CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    token_prefix VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    visibility_scope VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'MINIMAL_VERIFIED',
    label VARCHAR(120) NULL,
    expires_at DATETIME(6) NULL,
    revoked_at DATETIME(6) NULL,
    revocation_reason VARCHAR(255) NULL,
    last_accessed_at DATETIME(6) NULL,
    access_count BIGINT NOT NULL DEFAULT 0,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
        ON UPDATE CURRENT_TIMESTAMP(6),
    CONSTRAINT uq_passport_share_token_digest UNIQUE (token_digest),
    CONSTRAINT ck_passport_share_scope CHECK (visibility_scope IN ('MINIMAL_VERIFIED', 'FULL_PORTFOLIO')),
    CONSTRAINT ck_passport_share_access_count CHECK (access_count >= 0),
    CONSTRAINT fk_passport_share_student_reg FOREIGN KEY (college_id, student_user_id)
        REFERENCES account_registrations (organization_id, user_id),
    CONSTRAINT fk_passport_share_user FOREIGN KEY (student_user_id)
        REFERENCES users (id),
    INDEX ix_passport_share_student (student_user_id, created_at, id),
    INDEX ix_passport_share_digest_state (token_digest, revoked_at, expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
