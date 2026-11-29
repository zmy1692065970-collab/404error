-- Validate historical rows too. A missing historical reason must be reconciled from the audit trail.
ALTER TABLE audit_record ADD CONSTRAINT ck_audit_rejection_reason CHECK (
    approved OR (
        reject_reason IS NOT NULL
        AND length(regexp_replace(reject_reason, '^[\s　]+$', '')) > 0
    )
);
