ALTER TABLE capsule
    ADD COLUMN joint_opening BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN confirmed_by_id BIGINT NULL,
    ADD CONSTRAINT fk_capsule_confirmation FOREIGN KEY (confirmed_by_id) REFERENCES `user` (id),
    ADD CONSTRAINT ck_capsule_joint CHECK (
        (joint_opening = 0 AND confirmed_by_id IS NULL) OR
        (joint_opening = 1 AND recipient_user_id IS NULL AND
         (opened_by_id IS NULL OR (confirmed_by_id IS NOT NULL AND confirmed_by_id <> opened_by_id)))
    );
