ALTER TABLE capsule
    ADD COLUMN reply_to_id BIGINT NULL,
    ADD INDEX idx_capsule_reply (reply_to_id, couple_id),
    ADD CONSTRAINT fk_capsule_reply FOREIGN KEY (reply_to_id, couple_id)
        REFERENCES capsule (id, couple_id);
