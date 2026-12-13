CREATE TABLE subscription_plans (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    code VARCHAR(48) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    name VARCHAR(120) NOT NULL,
    description VARCHAR(500) NULL,
    audience VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    price_amount DECIMAL(12, 2) NOT NULL DEFAULT 0.00,
    currency CHAR(3) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'INR',
    billing_interval VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    duration_months INT NULL,
    free_tier BOOLEAN NOT NULL DEFAULT FALSE,
    trial_days INT NOT NULL DEFAULT 0,
    max_opportunities INT NULL,
    max_bookings_per_month INT NULL,
    max_staff_seats INT NULL,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_by BIGINT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
        ON UPDATE CURRENT_TIMESTAMP(6),
    CONSTRAINT uq_sub_plan_code UNIQUE (code),
    CONSTRAINT ck_sub_plan_name_len CHECK (CHAR_LENGTH(TRIM(name)) BETWEEN 2 AND 120),
    CONSTRAINT ck_sub_plan_audience CHECK (audience IN ('COLLEGE', 'INDUSTRY', 'BOTH')),
    CONSTRAINT ck_sub_plan_currency CHECK (currency IN ('INR')),
    CONSTRAINT ck_sub_plan_interval CHECK (billing_interval IN ('FREE_TIER', 'MONTHLY', 'YEARLY', 'ONGOING')),
    CONSTRAINT ck_sub_plan_duration CHECK (
        (billing_interval IN ('FREE_TIER', 'ONGOING') AND (duration_months IS NULL OR duration_months >= 1))
        OR (billing_interval IN ('MONTHLY', 'YEARLY') AND duration_months >= 1)
    ),
    CONSTRAINT ck_sub_plan_pricing CHECK (
        (free_tier = TRUE AND price_amount = 0.00)
        OR (free_tier = FALSE AND price_amount > 0.00)
    ),
    CONSTRAINT ck_sub_plan_trial CHECK (trial_days BETWEEN 0 AND 90),
    CONSTRAINT ck_sub_plan_limits CHECK (
        (max_opportunities IS NULL OR max_opportunities >= 0)
        AND (max_bookings_per_month IS NULL OR max_bookings_per_month >= 0)
        AND (max_staff_seats IS NULL OR max_staff_seats >= 0)
    ),
    CONSTRAINT fk_sub_plan_creator FOREIGN KEY (created_by) REFERENCES users (id),
    INDEX ix_sub_plan_audience_active (audience, is_active, free_tier, price_amount, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE subscription_plan_features (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    plan_id BIGINT NOT NULL,
    sort_order INT NOT NULL DEFAULT 0,
    feature_text VARCHAR(200) NOT NULL,
    CONSTRAINT uq_sub_plan_feature UNIQUE (plan_id, sort_order),
    CONSTRAINT fk_sub_plan_feature_plan FOREIGN KEY (plan_id) REFERENCES subscription_plans (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE organization_subscriptions (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    subscription_reference VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    organization_id BIGINT NOT NULL,
    organization_kind VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    plan_id BIGINT NOT NULL,
    plan_code_snapshot VARCHAR(48) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    plan_name_snapshot VARCHAR(120) NOT NULL,
    price_amount_snapshot DECIMAL(12, 2) NOT NULL,
    currency_snapshot CHAR(3) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'INR',
    billing_interval_snapshot VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    duration_months_snapshot INT NULL,
    free_tier_snapshot BOOLEAN NOT NULL,
    max_opportunities_snapshot INT NULL,
    max_bookings_per_month_snapshot INT NULL,
    max_staff_seats_snapshot INT NULL,
    status VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    active_org_lock BIGINT
        GENERATED ALWAYS AS (
            CASE WHEN status IN ('ACTIVE', 'TRIAL') THEN organization_id ELSE NULL END
        ) STORED,
    pending_org_lock BIGINT
        GENERATED ALWAYS AS (
            CASE WHEN status = 'PENDING_PAYMENT' THEN organization_id ELSE NULL END
        ) STORED,
    starts_at DATETIME(6) NOT NULL,
    expires_at DATETIME(6) NULL,
    cancelled_at DATETIME(6) NULL,
    cancellation_reason VARCHAR(500) NULL,
    renewal_of_subscription_id BIGINT NULL,
    initiated_by_user_id BIGINT NULL,
    activated_by_user_id BIGINT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
        ON UPDATE CURRENT_TIMESTAMP(6),
    CONSTRAINT uq_org_sub_reference UNIQUE (subscription_reference),
    CONSTRAINT uq_org_sub_active UNIQUE (active_org_lock),
    CONSTRAINT uq_org_sub_pending UNIQUE (pending_org_lock),
    CONSTRAINT ck_org_sub_kind CHECK (organization_kind IN ('COLLEGE', 'INDUSTRY')),
    CONSTRAINT ck_org_sub_price CHECK (price_amount_snapshot >= 0.00),
    CONSTRAINT ck_org_sub_status CHECK (status IN ('ACTIVE', 'TRIAL', 'PENDING_PAYMENT', 'EXPIRED', 'CANCELLED')),
    CONSTRAINT ck_org_sub_dates CHECK (expires_at IS NULL OR expires_at >= starts_at),
    CONSTRAINT fk_org_sub_org FOREIGN KEY (organization_id) REFERENCES organizations (id),
    CONSTRAINT fk_org_sub_plan FOREIGN KEY (plan_id) REFERENCES subscription_plans (id),
    CONSTRAINT fk_org_sub_renewal FOREIGN KEY (renewal_of_subscription_id) REFERENCES organization_subscriptions (id),
    CONSTRAINT fk_org_sub_initiator FOREIGN KEY (initiated_by_user_id) REFERENCES users (id),
    CONSTRAINT fk_org_sub_activator FOREIGN KEY (activated_by_user_id) REFERENCES users (id),
    INDEX ix_org_sub_org (organization_id, created_at, id),
    INDEX ix_org_sub_status_exp (status, expires_at, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE subscription_transactions (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    payment_reference VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    subscription_id BIGINT NOT NULL,
    organization_id BIGINT NOT NULL,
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
    active_sub_tx_lock BIGINT
        GENERATED ALWAYS AS (
            CASE WHEN status IN ('PENDING', 'INITIATED', 'SUCCEEDED') AND reconciliation_required = FALSE
                 THEN subscription_id ELSE NULL END
        ) STORED,
    attempt_number INT NOT NULL DEFAULT 1,
    failure_reason VARCHAR(500) NULL,
    reconciliation_required BOOLEAN NOT NULL DEFAULT FALSE,
    reconciliation_reason VARCHAR(500) NULL,
    verified_at DATETIME(6) NULL,
    settled_at DATETIME(6) NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
        ON UPDATE CURRENT_TIMESTAMP(6),
    CONSTRAINT uq_sub_tx_ref UNIQUE (payment_reference),
    CONSTRAINT uq_sub_tx_order UNIQUE (provider_order_id),
    CONSTRAINT uq_sub_tx_payment UNIQUE (provider_payment_id),
    CONSTRAINT uq_sub_tx_active UNIQUE (active_sub_tx_lock),
    CONSTRAINT ck_sub_tx_provider CHECK (provider IN ('RAZORPAY_TEST')),
    CONSTRAINT ck_sub_tx_amount CHECK (amount > 0.00 AND amount_minor > 0),
    CONSTRAINT ck_sub_tx_attempt CHECK (attempt_number >= 1),
    CONSTRAINT ck_sub_tx_status CHECK (status IN ('PENDING', 'INITIATED', 'SUCCEEDED', 'FAILED', 'REFUNDED')),
    CONSTRAINT fk_sub_tx_subscription FOREIGN KEY (subscription_id) REFERENCES organization_subscriptions (id),
    CONSTRAINT fk_sub_tx_org FOREIGN KEY (organization_id) REFERENCES organizations (id),
    CONSTRAINT fk_sub_tx_initiator FOREIGN KEY (initiated_by_user_id) REFERENCES users (id),
    INDEX ix_sub_tx_org (organization_id, status, created_at, id),
    INDEX ix_sub_tx_subscription (subscription_id, attempt_number, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE subscription_payment_attempts (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    subscription_transaction_id BIGINT NOT NULL,
    subscription_id BIGINT NOT NULL,
    attempt_number INT NOT NULL,
    event_type VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    status VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    provider_order_id VARCHAR(120) CHARACTER SET ascii COLLATE ascii_bin NULL,
    provider_payment_id VARCHAR(120) CHARACTER SET ascii COLLATE ascii_bin NULL,
    actor_id BIGINT NULL,
    details VARCHAR(500) NULL,
    occurred_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT ck_sub_attempt_status CHECK (status IN ('PENDING', 'INITIATED', 'SUCCEEDED', 'FAILED', 'REFUNDED')),
    CONSTRAINT fk_sub_attempt_tx FOREIGN KEY (subscription_transaction_id) REFERENCES subscription_transactions (id),
    CONSTRAINT fk_sub_attempt_sub FOREIGN KEY (subscription_id) REFERENCES organization_subscriptions (id),
    CONSTRAINT fk_sub_attempt_actor FOREIGN KEY (actor_id) REFERENCES users (id),
    INDEX ix_sub_attempt_tx (subscription_transaction_id, id),
    INDEX ix_sub_attempt_sub (subscription_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE subscription_status_history (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    subscription_id BIGINT NOT NULL,
    organization_id BIGINT NOT NULL,
    actor_user_id BIGINT NULL,
    event_type VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    previous_status VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NULL,
    new_status VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    reason VARCHAR(500) NULL,
    occurred_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT ck_sub_hist_new_status CHECK (new_status IN ('ACTIVE', 'TRIAL', 'PENDING_PAYMENT', 'EXPIRED', 'CANCELLED')),
    CONSTRAINT fk_sub_hist_sub FOREIGN KEY (subscription_id) REFERENCES organization_subscriptions (id),
    CONSTRAINT fk_sub_hist_org FOREIGN KEY (organization_id) REFERENCES organizations (id),
    CONSTRAINT fk_sub_hist_actor FOREIGN KEY (actor_user_id) REFERENCES users (id),
    INDEX ix_sub_hist_org (organization_id, occurred_at, id),
    INDEX ix_sub_hist_sub (subscription_id, occurred_at, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Seed demonstration catalog plans matching AGENTS.md Rule 15 (free initial access + optional paid showcase tiers).
-- No organization subscriptions or payment transactions are fabricated during migration.
INSERT INTO subscription_plans
    (code, name, description, audience, price_amount, currency, billing_interval, duration_months, free_tier, trial_days, max_opportunities, max_bookings_per_month, max_staff_seats, is_active)
VALUES
    ('COLLEGE_FREE_STARTER', 'College Free Initial Tier', 'Free initial access plan for verified colleges on ExpoSync.', 'COLLEGE', 0.00, 'INR', 'FREE_TIER', NULL, TRUE, 0, NULL, NULL, NULL, TRUE),
    ('COLLEGE_PRO_MONTHLY', 'College Pro Monthly (Demo)', 'Demonstration monthly college subscription tier with reporting and coordinator quota metadata.', 'COLLEGE', 1499.00, 'INR', 'MONTHLY', 1, FALSE, 0, NULL, 100, 25, TRUE),
    ('INDUSTRY_FREE_STARTER', 'Industry Free Initial Tier', 'Free initial access plan for verified industries on ExpoSync.', 'INDUSTRY', 0.00, 'INR', 'FREE_TIER', NULL, TRUE, 0, NULL, NULL, NULL, TRUE),
    ('INDUSTRY_PRO_MONTHLY', 'Industry Pro Monthly (Demo)', 'Demonstration monthly industry subscription tier with opportunity and staff quota metadata.', 'INDUSTRY', 2499.00, 'INR', 'MONTHLY', 1, FALSE, 0, 50, NULL, 25, TRUE);

INSERT INTO subscription_plan_features (plan_id, sort_order, feature_text)
SELECT id, 1, 'Student verification & department coordination' FROM subscription_plans WHERE code = 'COLLEGE_FREE_STARTER'
UNION ALL
SELECT id, 2, 'Participation review, bookings & attendance monitoring' FROM subscription_plans WHERE code = 'COLLEGE_FREE_STARTER'
UNION ALL
SELECT id, 3, 'Assessment review & credential oversight' FROM subscription_plans WHERE code = 'COLLEGE_FREE_STARTER'
UNION ALL
SELECT id, 1, 'All College Free Initial Tier workflows' FROM subscription_plans WHERE code = 'COLLEGE_PRO_MONTHLY'
UNION ALL
SELECT id, 2, 'Priority Razorpay Test Mode billing history showcase' FROM subscription_plans WHERE code = 'COLLEGE_PRO_MONTHLY'
UNION ALL
SELECT id, 3, 'Up to 100 monthly bookings & 25 coordinator seats (metadata quota)' FROM subscription_plans WHERE code = 'COLLEGE_PRO_MONTHLY'
UNION ALL
SELECT id, 1, 'Publish exposure opportunities & manage sessions' FROM subscription_plans WHERE code = 'INDUSTRY_FREE_STARTER'
UNION ALL
SELECT id, 2, 'Booking approvals, QR attendance & mentor assessments' FROM subscription_plans WHERE code = 'INDUSTRY_FREE_STARTER'
UNION ALL
SELECT id, 3, 'Digital certificate issuance & verified exposure reviews' FROM subscription_plans WHERE code = 'INDUSTRY_FREE_STARTER'
UNION ALL
SELECT id, 1, 'All Industry Free Initial Tier workflows' FROM subscription_plans WHERE code = 'INDUSTRY_PRO_MONTHLY'
UNION ALL
SELECT id, 2, 'Priority Razorpay Test Mode billing history showcase' FROM subscription_plans WHERE code = 'INDUSTRY_PRO_MONTHLY'
UNION ALL
SELECT id, 3, 'Up to 50 active opportunities & 25 staff seats (metadata quota)' FROM subscription_plans WHERE code = 'INDUSTRY_PRO_MONTHLY';
