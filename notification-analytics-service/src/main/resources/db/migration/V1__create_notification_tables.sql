CREATE TABLE notifications (
    id           CHAR(36)     NOT NULL,
    user_id      CHAR(36)     NOT NULL,
    event_type   VARCHAR(50)  NOT NULL,
    title        VARCHAR(150) NOT NULL,
    message      VARCHAR(500) NOT NULL,
    reference_id CHAR(36)     NULL,
    is_read      BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at   TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    INDEX idx_notifications_user (user_id, is_read, created_at)
) ENGINE=InnoDB;

CREATE TABLE support_tickets (
    id          CHAR(36)     NOT NULL,
    user_id     CHAR(36)     NOT NULL,
    category    VARCHAR(40)  NOT NULL,
    subject     VARCHAR(150) NOT NULL,
    description TEXT         NOT NULL,
    created_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    INDEX idx_support_user (user_id)
) ENGINE=InnoDB;
