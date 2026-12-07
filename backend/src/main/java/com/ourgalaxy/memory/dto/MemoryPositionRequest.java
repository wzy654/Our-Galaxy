package com.ourgalaxy.memory.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

public record MemoryPositionRequest(
        @NotNull @DecimalMin("-24") @DecimalMax("24") BigDecimal positionX,
        @NotNull @DecimalMin("-16") @DecimalMax("16") BigDecimal positionY,
        @NotNull @DecimalMin("-20") @DecimalMax("14") BigDecimal positionZ
) {
}
