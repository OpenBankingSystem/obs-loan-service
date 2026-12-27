CREATE SCHEMA IF NOT EXISTS loan;
CREATE TABLE loan.loan_offer (
    id UUID PRIMARY KEY, valid_from DATE NOT NULL, valid_until DATE, bank_code VARCHAR(64) NOT NULL, active BOOLEAN NOT NULL, payload TEXT NOT NULL, version BIGINT NOT NULL DEFAULT 0
);
CREATE TABLE loan.loan_application (
    id UUID PRIMARY KEY, client_id UUID NOT NULL, idempotency_key VARCHAR(128) NOT NULL, fingerprint VARCHAR(64) NOT NULL,
    status VARCHAR(40) NOT NULL, payload TEXT NOT NULL, version BIGINT NOT NULL DEFAULT 0,
    UNIQUE(client_id, idempotency_key)
);
CREATE INDEX loan_application_client ON loan.loan_application(client_id, id);
CREATE TABLE loan.submission_outbox (
    id UUID PRIMARY KEY REFERENCES loan.loan_application(id), client_id UUID NOT NULL, payload TEXT NOT NULL,
    next_attempt TIMESTAMP WITH TIME ZONE NOT NULL, attempts INTEGER NOT NULL DEFAULT 0,
    completed BOOLEAN NOT NULL DEFAULT FALSE, last_error VARCHAR(80), version BIGINT NOT NULL DEFAULT 0
);
CREATE INDEX submission_due ON loan.submission_outbox(completed, next_attempt);

CREATE TABLE loan.loan_agreement (
    id UUID PRIMARY KEY, client_id UUID NOT NULL, provider_code VARCHAR(64) NOT NULL, external_loan_id VARCHAR(100) NOT NULL,
    bank_revision BIGINT NOT NULL, payload TEXT NOT NULL, version BIGINT NOT NULL DEFAULT 0,
    UNIQUE(client_id,provider_code,external_loan_id)
);
CREATE INDEX loan_agreement_client ON loan.loan_agreement(client_id,id);
