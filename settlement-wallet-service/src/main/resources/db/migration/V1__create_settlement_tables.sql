CREATE TABLE settlements (
    id                CHAR(36)       NOT NULL,
    group_id          CHAR(36)       NOT NULL,
    payer_id          CHAR(36)       NOT NULL,
    payee_id          CHAR(36)       NOT NULL,
    payee_upi_id      VARCHAR(100)   NULL,
    payee_name        VARCHAR(100)   NULL,
    amount            DECIMAL(12, 2) NOT NULL,
    currency          VARCHAR(10)    NOT NULL DEFAULT 'INR',
    status            ENUM('PENDING', 'CONFIRMATION_PENDING', 'COMPLETED', 'REJECTED') NOT NULL DEFAULT 'PENDING',
    utr_reference     VARCHAR(64)    NULL,
    rejection_remarks VARCHAR(500)   NULL,
    idempotency_key   VARCHAR(100)   NULL,
    created_at        TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at        TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_settlement_idempotency (idempotency_key),
    INDEX idx_settlement_group (group_id),
    INDEX idx_settlement_payer (payer_id),
    INDEX idx_settlement_payee (payee_id),
    INDEX idx_settlement_status (status)
) ENGINE=InnoDB;

CREATE TABLE group_ledger_entries (
    id           CHAR(36)       NOT NULL,
    source_id    CHAR(36)       NOT NULL,
    group_id     CHAR(36)       NOT NULL,
    user_id      CHAR(36)       NOT NULL,
    delta_amount DECIMAL(12, 2) NOT NULL,
    entry_type   VARCHAR(30)    NOT NULL,
    created_at   TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_ledger_source_user (source_id, user_id, entry_type),
    INDEX idx_gle_group (group_id)
) ENGINE=InnoDB;
