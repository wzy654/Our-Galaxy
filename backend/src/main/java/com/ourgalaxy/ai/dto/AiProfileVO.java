package com.ourgalaxy.ai.dto;

import java.time.LocalDateTime;
import java.util.List;

public record AiProfileVO(
        long id,
        String content,
        int version,
        LocalDateTime updatedAt,
        List<AiProfileRevisionVO> revisions
) {
}
