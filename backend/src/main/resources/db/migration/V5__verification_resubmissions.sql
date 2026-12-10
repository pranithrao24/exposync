ALTER TABLE organizations
    ADD COLUMN application_revision INT NOT NULL DEFAULT 1;

ALTER TABLE organization_verification_documents
    ADD COLUMN media_type VARCHAR(32) NOT NULL DEFAULT 'image/png',
    ADD COLUMN application_revision INT NOT NULL DEFAULT 1,
    ADD UNIQUE KEY uq_org_revision_category (organization_id, application_revision, category),
    DROP INDEX uq_org_document_category;
