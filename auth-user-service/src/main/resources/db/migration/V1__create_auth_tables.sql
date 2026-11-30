CREATE TABLE users (
    id            CHAR(36)     NOT NULL,
    full_name     VARCHAR(100) NOT NULL,
    email         VARCHAR(150) NULL,
    phone_number  VARCHAR(20)  NULL,
    password_hash VARCHAR(255) NULL,
    google_sub    VARCHAR(100) NULL,
    upi_id        VARCHAR(100) NULL,
    is_verified   BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_users_email (email),
    UNIQUE KEY uk_users_phone (phone_number),
    UNIQUE KEY uk_users_google_sub (google_sub)
) ENGINE=InnoDB;

CREATE TABLE expense_groups (
    id          CHAR(36)                               NOT NULL,
    name        VARCHAR(100)                           NOT NULL,
    group_type  ENUM('PG_HOSTEL', 'TRIP', 'HOUSEHOLD') NOT NULL,
    invite_code VARCHAR(12)                            NOT NULL,
    created_by  CHAR(36)                               NOT NULL,
    created_at  TIMESTAMP                              NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_groups_invite_code (invite_code),
    INDEX idx_groups_creator (created_by),
    CONSTRAINT fk_groups_creator FOREIGN KEY (created_by) REFERENCES users(id)
) ENGINE=InnoDB;

CREATE TABLE group_members (
    group_id  CHAR(36)                NOT NULL,
    user_id   CHAR(36)                NOT NULL,
    role      ENUM('ADMIN', 'MEMBER') NOT NULL DEFAULT 'MEMBER',
    joined_at TIMESTAMP               NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (group_id, user_id),
    INDEX idx_gm_user (user_id),
    CONSTRAINT fk_gm_group FOREIGN KEY (group_id) REFERENCES expense_groups(id) ON DELETE CASCADE,
    CONSTRAINT fk_gm_user  FOREIGN KEY (user_id)  REFERENCES users(id)          ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE TABLE user_devices (
    id         CHAR(36)                      NOT NULL,
    user_id    CHAR(36)                      NOT NULL,
    push_token VARCHAR(255)                  NOT NULL,
    platform   ENUM('WEB', 'ANDROID', 'IOS') NOT NULL,
    updated_at TIMESTAMP                     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    INDEX idx_devices_user (user_id),
    CONSTRAINT fk_devices_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB;
