ALTER TABLE capsule
    ADD COLUMN memory_id BIGINT NULL,
    ADD CONSTRAINT fk_capsule_memory FOREIGN KEY (memory_id, couple_id)
        REFERENCES memory_event (id, couple_id);
