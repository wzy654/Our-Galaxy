package com.ourgalaxy.memory.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

public record MemoryStar(
        Long id, String title, LocalDate eventDate, String locationName, String starType,
        BigDecimal latitude, BigDecimal longitude,
        BigDecimal positionX, BigDecimal positionY, BigDecimal positionZ,
        Long coverFileId, Long mediaCount
) {
}
