ALTER TABLE notifications
    ADD COLUMN group_id CHAR(36) NULL AFTER reference_id,
    ADD COLUMN group_name VARCHAR(150) NULL AFTER group_id;
