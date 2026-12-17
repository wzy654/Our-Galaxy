package com.ourgalaxy.capsule;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public record CapsuleRequest(
        @NotBlank @Size(max = 200) String title,
        @NotBlank @Size(max = 20000) String content,
        @NotNull Recipient recipient,
        boolean jointOpening,
        Long replyToId,
        @NotNull Instant openAt
) {
    public enum Recipient { SELF, PARTNER, BOTH }
}
