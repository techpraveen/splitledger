CREATE DATABASE IF NOT EXISTS splitledger_auth_db CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE DATABASE IF NOT EXISTS splitledger_ledger_db CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE DATABASE IF NOT EXISTS splitledger_settlement_db CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE DATABASE IF NOT EXISTS splitledger_analytics_db CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;

GRANT ALL PRIVILEGES ON splitledger_auth_db.* TO 'splitledger'@'%';
GRANT ALL PRIVILEGES ON splitledger_ledger_db.* TO 'splitledger'@'%';
GRANT ALL PRIVILEGES ON splitledger_settlement_db.* TO 'splitledger'@'%';
GRANT ALL PRIVILEGES ON splitledger_analytics_db.* TO 'splitledger'@'%';
FLUSH PRIVILEGES;
