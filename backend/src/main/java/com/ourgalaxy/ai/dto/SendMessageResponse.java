package com.ourgalaxy.ai.dto;

public record SendMessageResponse(
        AiMessageVO userMessage,
        AiMessageVO assistantMessage,
        int profileVersion,
        boolean profileUpdated,
        String notice
) {
}
