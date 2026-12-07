package com.ourgalaxy.ai.dto;

import java.util.List;

public record AiConversationVO(
        long id,
        String title,
        AiPartnerVO partner,
        List<AiMessageVO> messages,
        boolean aiConfigured,
        int sharedMemoryCount
) {
}
