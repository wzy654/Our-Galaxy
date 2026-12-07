package com.ourgalaxy.memory;

import java.time.LocalDate;
import java.util.List;

/**
 * 一条共同回忆的轻量摘要，用于注入 AI 伴侣的上下文。
 */
public record MemoryDigest(
        Long id,
        LocalDate eventDate,
        String title,
        String locationName,
        List<String> tags,
        String creatorName,
        String excerpt
) {
}
