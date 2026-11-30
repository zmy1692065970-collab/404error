ALTER TABLE report_ticket ADD COLUMN evidence_requested BOOLEAN NOT NULL DEFAULT FALSE;

UPDATE report_ticket SET evidence_requested = TRUE
WHERE status = 'PENDING' AND evidence_deadline IS NOT NULL;
