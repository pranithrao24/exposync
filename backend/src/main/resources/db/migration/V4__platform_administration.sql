ALTER TABLE organizations
    ADD COLUMN rejected_at DATETIME(6) NULL,
    ADD COLUMN suspended_at DATETIME(6) NULL,
    ADD INDEX ix_org_kind_review (kind, verified_at, rejected_at, suspended_at, id);

CREATE TABLE organization_verification_documents (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    organization_id BIGINT NOT NULL,
    uploaded_by BIGINT NOT NULL,
    category VARCHAR(24) NOT NULL,
    content MEDIUMBLOB NOT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    reviewed_at DATETIME(6) NULL,
    reviewed_by BIGINT NULL,
    accepted BOOLEAN NULL,
    review_reason VARCHAR(500) NULL,
    UNIQUE KEY uq_org_document_category (organization_id, category),
    FOREIGN KEY (organization_id) REFERENCES organizations(id),
    FOREIGN KEY (uploaded_by) REFERENCES users(id),
    FOREIGN KEY (reviewed_by) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE admin_audit_events (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    actor_id BIGINT NOT NULL,
    action VARCHAR(40) NOT NULL,
    target_type VARCHAR(24) NOT NULL,
    target_id BIGINT NOT NULL,
    occurred_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    outcome VARCHAR(24) NOT NULL,
    reason VARCHAR(500) NULL,
    FOREIGN KEY (actor_id) REFERENCES users(id),
    INDEX ix_audit_target (target_type, target_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
