ALTER TABLE favorite ADD COLUMN watched_price NUMERIC(12,2);
ALTER TABLE consultation_message ADD COLUMN recipient_read BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE consultation_message ALTER COLUMN recipient_read SET DEFAULT FALSE;
