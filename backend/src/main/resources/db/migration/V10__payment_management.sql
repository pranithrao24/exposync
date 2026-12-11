CREATE TABLE payment_transactions (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    payment_reference VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    booking_id BIGINT NOT NULL,
    college_id BIGINT NOT NULL,
    industry_id BIGINT NOT NULL,
    initiated_by_user_id BIGINT NOT NULL,
    provider VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'RAZORPAY_TEST',
    provider_order_id VARCHAR(120) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    provider_payment_id VARCHAR(120) CHARACTER SET ascii COLLATE ascii_bin NULL,
    provider_signature VARCHAR(256) CHARACTER SET ascii COLLATE ascii_bin NULL,
    receipt VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    amount DECIMAL(12, 2) NOT NULL,
    amount_minor BIGINT NOT NULL,
    currency CHAR(3) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'INR',
    status VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'INITIATED',
    active_booking_lock BIGINT
        GENERATED ALWAYS AS (
            CASE WHEN status IN ('PENDING', 'INITIATED', 'SUCCEEDED') AND reconciliation_required = FALSE
                 THEN booking_id ELSE NULL END
        ) STORED,
    attempt_number INT NOT NULL DEFAULT 1,
    acknowledgement_note VARCHAR(500) NULL,
    failure_reason VARCHAR(500) NULL,
    reconciliation_required BOOLEAN NOT NULL DEFAULT FALSE,
    reconciliation_reason VARCHAR(500) NULL,
    verified_at DATETIME(6) NULL,
    settled_at DATETIME(6) NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
        ON UPDATE CURRENT_TIMESTAMP(6),
    CONSTRAINT uq_payment_reference UNIQUE (payment_reference),
    CONSTRAINT uq_payment_provider_order UNIQUE (provider_order_id),
    CONSTRAINT uq_payment_provider_payment UNIQUE (provider_payment_id),
    CONSTRAINT uq_payment_active_booking UNIQUE (active_booking_lock),
    CONSTRAINT ck_payment_provider CHECK (provider IN ('RAZORPAY_TEST')),
    CONSTRAINT ck_payment_amount CHECK (amount > 0.00 AND amount_minor > 0),
    CONSTRAINT ck_payment_attempt CHECK (attempt_number >= 1),
    CONSTRAINT ck_payment_status CHECK (status IN ('PENDING', 'INITIATED', 'SUCCEEDED', 'FAILED', 'REFUNDED')),
    CONSTRAINT fk_payment_booking FOREIGN KEY (booking_id) REFERENCES bookings (id),
    CONSTRAINT fk_payment_college_initiator FOREIGN KEY (college_id, initiated_by_user_id)
        REFERENCES account_registrations (organization_id, user_id),
    CONSTRAINT fk_payment_industry FOREIGN KEY (industry_id) REFERENCES organizations (id),
    INDEX ix_payment_college (college_id, status, created_at, id),
    INDEX ix_payment_industry (industry_id, status, created_at, id),
    INDEX ix_payment_booking (booking_id, attempt_number, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE payment_attempts (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    payment_transaction_id BIGINT NOT NULL,
    booking_id BIGINT NOT NULL,
    attempt_number INT NOT NULL,
    event_type VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    status VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    provider_order_id VARCHAR(120) CHARACTER SET ascii COLLATE ascii_bin NULL,
    provider_payment_id VARCHAR(120) CHARACTER SET ascii COLLATE ascii_bin NULL,
    actor_id BIGINT NULL,
    details VARCHAR(500) NULL,
    occurred_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT ck_payment_attempt_status CHECK (status IN ('PENDING', 'INITIATED', 'SUCCEEDED', 'FAILED', 'REFUNDED')),
    CONSTRAINT fk_payment_attempt_tx FOREIGN KEY (payment_transaction_id) REFERENCES payment_transactions (id),
    CONSTRAINT fk_payment_attempt_booking FOREIGN KEY (booking_id) REFERENCES bookings (id),
    CONSTRAINT fk_payment_attempt_actor FOREIGN KEY (actor_id) REFERENCES users (id),
    INDEX ix_payment_attempt_tx (payment_transaction_id, id),
    INDEX ix_payment_attempt_booking (booking_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE payment_webhook_events (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    provider VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    event_id VARCHAR(160) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    event_type VARCHAR(80) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    payload_sha256 CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    provider_order_id VARCHAR(120) CHARACTER SET ascii COLLATE ascii_bin NULL,
    provider_payment_id VARCHAR(120) CHARACTER SET ascii COLLATE ascii_bin NULL,
    processing_status VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    received_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT uq_webhook_provider_event UNIQUE (provider, event_id),
    INDEX ix_webhook_order (provider_order_id, received_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
