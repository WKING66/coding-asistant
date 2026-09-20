-- Copy to production-admin.sql (ignored by Git), replace both placeholders,
-- execute once, then remove the copied file from the server.
USE coding_assistant;

INSERT INTO app_user (email, password_hash, role, status, must_change_password)
VALUES ('REPLACE_WITH_ADMIN_EMAIL', 'REPLACE_WITH_BCRYPT_HASH', 'ADMIN', 'ACTIVE', 1);
