package com.ourgalaxy.ai.dto;

import java.time.LocalDateTime;

public record AiMessageVO(
        long id,
        String role,
        String content,
        int profileVersion,
        LocalDateTime createdAt
) {
}
