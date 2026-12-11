package com.ourgalaxy.space.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/**
 * 编辑宇宙设置的请求。纪念日允许为 null，表示清除纪念日。
 */
public record UpdateSpaceRequest(
        @NotBlank @Size(max = 100) String name,
        @PastOrPresent LocalDate anniversaryDate,
        @Size(max = 500) String description
) {
}
