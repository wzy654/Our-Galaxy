ALTER TABLE capsule
    ADD UNIQUE KEY uk_capsule_id_space (id, couple_id);

ALTER TABLE file_object DROP CHECK ck_file_object_purpose;

ALTER TABLE file_object
    ADD COLUMN capsule_id BIGINT NULL AFTER purpose,
    ADD KEY idx_file_capsule (capsule_id, couple_id, deleted),
    ADD CONSTRAINT fk_file_capsule FOREIGN KEY (capsule_id, couple_id)
        REFERENCES capsule (id, couple_id),
    ADD CONSTRAINT ck_file_object_purpose CHECK (
        (purpose = 'CAPSULE' AND capsule_id IS NOT NULL AND couple_id IS NOT NULL)
        OR (purpose IN ('MEMORY', 'AVATAR') AND capsule_id IS NULL)
    );
