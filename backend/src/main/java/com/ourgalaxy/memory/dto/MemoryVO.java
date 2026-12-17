package com.ourgalaxy.memory.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public record MemoryVO(
        Long id,
        Integer contentVersion,
        String title,
        String content,
        LocalDate eventDate,
        String locationName,
        BigDecimal latitude,
        BigDecimal longitude,
        BigDecimal positionX,
        BigDecimal positionY,
        BigDecimal positionZ,
        String starType,
        Long creatorId,
        String creatorName,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        List<String> tags,
        List<MemoryMediaVO> media
) {
}
