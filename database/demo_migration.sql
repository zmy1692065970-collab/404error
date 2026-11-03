-- MySQL-only compatibility migration for the first application version.
-- Run after init_schema.sql. The statements are idempotent for local setup.
USE `campus_trade`;

ALTER TABLE `user_account`
    ADD COLUMN IF NOT EXISTS `password_hash` VARCHAR(255) NULL AFTER `email`,
    ADD COLUMN IF NOT EXISTS `role` VARCHAR(20) NOT NULL DEFAULT 'STUDENT' AFTER `account_status`;

