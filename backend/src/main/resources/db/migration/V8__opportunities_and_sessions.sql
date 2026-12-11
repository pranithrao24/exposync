CREATE TABLE industry_opportunities (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    industry_id BIGINT NOT NULL,
    created_by BIGINT NOT NULL,
    title VARCHAR(160) NOT NULL,
    exposure_type VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    description VARCHAR(2000) NOT NULL,
    delivery_mode VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    location VARCHAR(255) NULL,
    pricing_type VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    base_price DECIMAL(10, 2) NOT NULL DEFAULT 0.00,
    currency CHAR(3) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'INR',
    eligibility_criteria VARCHAR(500) NULL,
    safety_notes VARCHAR(1000) NULL,
    status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'DRAFT',
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
        ON UPDATE CURRENT_TIMESTAMP(6),
    CONSTRAINT ck_opportunity_exposure_type CHECK (exposure_type IN (
        'INDUSTRIAL_VISIT',
        'PRACTICAL_TRAINING',
        'PROFESSIONAL_SHADOWING',
        'LIVE_INDUSTRY_PROJECT',
        'SUPERVISED_EQUIPMENT_USAGE'
    )),
    CONSTRAINT ck_opportunity_delivery_mode CHECK (delivery_mode IN ('ON_SITE', 'HYBRID', 'REMOTE')),
    CONSTRAINT ck_opportunity_pricing_type CHECK (pricing_type IN ('FREE', 'PAID')),
    CONSTRAINT ck_opportunity_price CHECK (
        (pricing_type = 'FREE' AND base_price = 0.00)
        OR (pricing_type = 'PAID' AND base_price > 0.00)
    ),
    CONSTRAINT ck_opportunity_status CHECK (status IN ('DRAFT', 'PUBLISHED', 'PAUSED', 'ARCHIVED')),
    CONSTRAINT ck_opportunity_location CHECK (
        delivery_mode = 'REMOTE' OR (location IS NOT NULL AND CHAR_LENGTH(TRIM(location)) > 0)
    ),
    CONSTRAINT fk_opportunity_industry FOREIGN KEY (industry_id) REFERENCES organizations (id),
    CONSTRAINT fk_opportunity_creator FOREIGN KEY (created_by) REFERENCES users (id),
    INDEX ix_opportunity_industry_status (industry_id, status, updated_at, id),
    INDEX ix_opportunity_discovery (status, exposure_type, delivery_mode, pricing_type, updated_at, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE exposure_sessions (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    opportunity_id BIGINT NOT NULL,
    industry_id BIGINT NOT NULL,
    created_by BIGINT NOT NULL,
    title VARCHAR(120) NOT NULL,
    start_at DATETIME(6) NOT NULL,
    end_at DATETIME(6) NOT NULL,
    capacity INT NOT NULL,
    booked_count INT NOT NULL DEFAULT 0,
    pricing_type VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    price DECIMAL(10, 2) NOT NULL DEFAULT 0.00,
    currency CHAR(3) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'INR',
    state VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'SCHEDULED',
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
        ON UPDATE CURRENT_TIMESTAMP(6),
    CONSTRAINT ck_session_dates CHECK (end_at > start_at),
    CONSTRAINT ck_session_capacity CHECK (
        capacity >= 1 AND capacity <= 5000 AND booked_count >= 0 AND booked_count <= capacity
    ),
    CONSTRAINT ck_session_pricing_type CHECK (pricing_type IN ('FREE', 'PAID')),
    CONSTRAINT ck_session_price CHECK (
        (pricing_type = 'FREE' AND price = 0.00)
        OR (pricing_type = 'PAID' AND price > 0.00)
    ),
    CONSTRAINT ck_session_state CHECK (state IN ('SCHEDULED', 'OPEN', 'FULL', 'CANCELLED', 'COMPLETED')),
    CONSTRAINT fk_session_opportunity FOREIGN KEY (opportunity_id) REFERENCES industry_opportunities (id),
    CONSTRAINT fk_session_industry FOREIGN KEY (industry_id) REFERENCES organizations (id),
    CONSTRAINT fk_session_creator FOREIGN KEY (created_by) REFERENCES users (id),
    INDEX ix_session_opportunity (opportunity_id, start_at, id),
    INDEX ix_session_industry_state (industry_id, state, start_at, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
