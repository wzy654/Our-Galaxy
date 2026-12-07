package com.ourgalaxy.ai.dto;

import java.time.LocalDateTime;

public record AiProfileRevisionVO(
        int version,
        String source,
        String reason,
        LocalDateTime createdAt
) {
}
