ALTER TABLE `memory_event`
    ADD COLUMN `position_x` DECIMAL(10, 4) NULL AFTER `longitude`,
    ADD COLUMN `position_y` DECIMAL(10, 4) NULL AFTER `position_x`,
    ADD COLUMN `position_z` DECIMAL(10, 4) NULL AFTER `position_y`,
    ADD CONSTRAINT `ck_memory_event_position_complete`
        CHECK (
            (`position_x` IS NULL AND `position_y` IS NULL AND `position_z` IS NULL)
            OR
            (`position_x` IS NOT NULL AND `position_y` IS NOT NULL AND `position_z` IS NOT NULL)
        ),
    ADD CONSTRAINT `ck_memory_event_position_x`
        CHECK (`position_x` IS NULL OR `position_x` BETWEEN -24 AND 24),
    ADD CONSTRAINT `ck_memory_event_position_y`
        CHECK (`position_y` IS NULL OR `position_y` BETWEEN -16 AND 16),
    ADD CONSTRAINT `ck_memory_event_position_z`
        CHECK (`position_z` IS NULL OR `position_z` BETWEEN -20 AND 14);
