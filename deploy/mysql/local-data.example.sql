-- Copy this file to local-data.sql (ignored by Git), then replace every
-- REPLACE_* placeholder before executing it. Never commit the copied file.

USE coding_assistant;

CREATE USER IF NOT EXISTS 'coding_assistant'@'localhost'
    IDENTIFIED BY 'REPLACE_WITH_LOCAL_DB_PASSWORD';
GRANT ALL PRIVILEGES ON coding_assistant.* TO 'coding_assistant'@'localhost';

INSERT IGNORE INTO app_user (
    email,
    password_hash,
    role,
    status,
    must_change_password
) VALUES (
    'REPLACE_WITH_ADMIN_EMAIL',
    'REPLACE_WITH_BCRYPT_HASH',
    'ADMIN',
    'ACTIVE',
    1
);
