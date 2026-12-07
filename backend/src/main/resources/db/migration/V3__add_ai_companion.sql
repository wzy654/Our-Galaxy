ALTER TABLE `ai_record`
    MODIFY COLUMN `prompt` MEDIUMTEXT NOT NULL;

CREATE TABLE `ai_profile` (
    `id` BIGINT NOT NULL AUTO_INCREMENT,
    `couple_id` BIGINT NOT NULL,
    `user_id` BIGINT NOT NULL,
    `content_md` MEDIUMTEXT NOT NULL,
    `version` INT NOT NULL DEFAULT 1,
    `create_time` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    `update_time` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    `deleted` TINYINT NOT NULL DEFAULT 0,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_ai_profile_owner` (`couple_id`, `user_id`),
    KEY `idx_ai_profile_space_deleted` (`couple_id`, `deleted`),
    CONSTRAINT `fk_ai_profile_space` FOREIGN KEY (`couple_id`) REFERENCES `couple_space` (`id`),
    CONSTRAINT `fk_ai_profile_user` FOREIGN KEY (`user_id`) REFERENCES `user` (`id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE `ai_profile_revision` (
    `id` BIGINT NOT NULL AUTO_INCREMENT,
    `profile_id` BIGINT NOT NULL,
    `couple_id` BIGINT NOT NULL,
    `user_id` BIGINT NOT NULL,
    `version` INT NOT NULL,
    `content_md` MEDIUMTEXT NOT NULL,
    `source` ENUM('INITIAL', 'MANUAL', 'AI') NOT NULL,
    `reason` VARCHAR(255) NULL,
    `create_time` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    `update_time` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    `deleted` TINYINT NOT NULL DEFAULT 0,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_ai_profile_revision` (`profile_id`, `version`),
    KEY `idx_ai_profile_revision_owner` (`couple_id`, `user_id`, `version`),
    CONSTRAINT `fk_ai_profile_revision_profile` FOREIGN KEY (`profile_id`) REFERENCES `ai_profile` (`id`),
    CONSTRAINT `fk_ai_profile_revision_space` FOREIGN KEY (`couple_id`) REFERENCES `couple_space` (`id`),
    CONSTRAINT `fk_ai_profile_revision_user` FOREIGN KEY (`user_id`) REFERENCES `user` (`id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE `ai_conversation` (
    `id` BIGINT NOT NULL AUTO_INCREMENT,
    `couple_id` BIGINT NOT NULL,
    `user_id` BIGINT NOT NULL,
    `title` VARCHAR(100) NOT NULL DEFAULT '我们的对话',
    `create_time` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    `update_time` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    `deleted` TINYINT NOT NULL DEFAULT 0,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_ai_conversation_owner` (`couple_id`, `user_id`),
    KEY `idx_ai_conversation_space_deleted` (`couple_id`, `deleted`),
    CONSTRAINT `fk_ai_conversation_space` FOREIGN KEY (`couple_id`) REFERENCES `couple_space` (`id`),
    CONSTRAINT `fk_ai_conversation_user` FOREIGN KEY (`user_id`) REFERENCES `user` (`id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;

CREATE TABLE `ai_message` (
    `id` BIGINT NOT NULL AUTO_INCREMENT,
    `conversation_id` BIGINT NOT NULL,
    `couple_id` BIGINT NOT NULL,
    `user_id` BIGINT NOT NULL,
    `role` ENUM('USER', 'ASSISTANT') NOT NULL,
    `content` MEDIUMTEXT NOT NULL,
    `profile_version` INT NOT NULL,
    `create_time` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    `update_time` DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    `deleted` TINYINT NOT NULL DEFAULT 0,
    PRIMARY KEY (`id`),
    KEY `idx_ai_message_conversation_time` (`conversation_id`, `create_time`, `id`),
    KEY `idx_ai_message_owner` (`couple_id`, `user_id`, `deleted`),
    CONSTRAINT `fk_ai_message_conversation` FOREIGN KEY (`conversation_id`) REFERENCES `ai_conversation` (`id`),
    CONSTRAINT `fk_ai_message_space` FOREIGN KEY (`couple_id`) REFERENCES `couple_space` (`id`),
    CONSTRAINT `fk_ai_message_user` FOREIGN KEY (`user_id`) REFERENCES `user` (`id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
