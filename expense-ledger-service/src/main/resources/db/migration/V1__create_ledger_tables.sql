CREATE TABLE expenses (
    id              CHAR(36)       NOT NULL,
    group_id        CHAR(36)       NOT NULL,
    paid_by_user_id CHAR(36)       NOT NULL,
    title           VARCHAR(150)   NOT NULL,
    category        VARCHAR(50)    NOT NULL DEFAULT 'GENERAL',
    total_amount    DECIMAL(12, 2) NOT NULL,
    currency        VARCHAR(10)    NOT NULL DEFAULT 'INR',
    created_at      TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    INDEX idx_expenses_group (group_id),
    INDEX idx_expenses_payer (paid_by_user_id)
) ENGINE=InnoDB;

CREATE TABLE expense_splits (
    id          CHAR(36)       NOT NULL,
    expense_id  CHAR(36)       NOT NULL,
    user_id     CHAR(36)       NOT NULL,
    owed_amount DECIMAL(12, 2) NOT NULL,
    PRIMARY KEY (id),
    INDEX idx_splits_expense (expense_id),
    INDEX idx_splits_user (user_id),
    CONSTRAINT fk_splits_expense FOREIGN KEY (expense_id) REFERENCES expenses(id) ON DELETE CASCADE
) ENGINE=InnoDB;
