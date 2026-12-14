ALTER TABLE industry_opportunities
    ADD COLUMN target_college_id BIGINT NULL AFTER industry_id,
    ADD CONSTRAINT fk_opportunity_target_college FOREIGN KEY (target_college_id) REFERENCES organizations (id),
    ADD INDEX ix_opportunity_target_college (target_college_id, status, updated_at, id);

ALTER TABLE exposure_sessions
    ADD COLUMN target_college_id BIGINT NULL AFTER industry_id,
    ADD CONSTRAINT fk_session_target_college FOREIGN KEY (target_college_id) REFERENCES organizations (id),
    ADD INDEX ix_session_target_college (opportunity_id, target_college_id, state, end_at, id);
