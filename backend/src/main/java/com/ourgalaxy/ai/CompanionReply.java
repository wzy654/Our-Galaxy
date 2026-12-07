package com.ourgalaxy.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;

public record CompanionReply(
        String reply,
        String memoryEntry,
        boolean structured
) {

    public static CompanionReply parse(ObjectMapper objectMapper, String content) {
        String cleaned = content == null ? "" : content.trim();
        if (cleaned.startsWith("```")) {
            int firstLineBreak = cleaned.indexOf('\n');
            if (firstLineBreak >= 0) {
                cleaned = cleaned.substring(firstLineBreak + 1).trim();
            }
            if (cleaned.endsWith("```")) {
                cleaned = cleaned.substring(0, cleaned.length() - 3).trim();
            }
        }

        try {
            JsonNode root = objectMapper.readTree(cleaned);
            JsonNode replyNode = root.path("reply");
            if (!replyNode.isTextual() || replyNode.asText().isBlank()) {
                return new CompanionReply(cleaned, null, false);
            }
            JsonNode memory = root.path("memory");
            String entry = MarkdownMemoryUpdater.normalizeEntry(memory.path("entry").asText(""));
            boolean shouldSave = memory.path("shouldSave").asBoolean(false) && entry != null;
            return new CompanionReply(replyNode.asText().trim(), shouldSave ? entry : null, true);
        } catch (IOException exception) {
            return new CompanionReply(cleaned, null, false);
        }
    }
}
