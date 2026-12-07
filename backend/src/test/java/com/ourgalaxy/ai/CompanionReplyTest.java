package com.ourgalaxy.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CompanionReplyTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void shouldParseStructuredReplyAndMemory() {
        CompanionReply reply = CompanionReply.parse(objectMapper, """
                {"reply":"好呀，我记住了。","memory":{"shouldSave":true,"entry":"喜欢在雨天喝热可可"}}
                """);

        assertEquals("好呀，我记住了。", reply.reply());
        assertEquals("喜欢在雨天喝热可可", reply.memoryEntry());
        assertTrue(reply.structured());
    }

    @Test
    void shouldParseFencedJson() {
        CompanionReply reply = CompanionReply.parse(objectMapper, """
                ```json
                {"reply":"我在。","memory":{"shouldSave":false,"entry":""}}
                ```
                """);

        assertEquals("我在。", reply.reply());
        assertNull(reply.memoryEntry());
        assertTrue(reply.structured());
    }

    @Test
    void shouldFallBackToPlainTextWithoutMemory() {
        CompanionReply reply = CompanionReply.parse(objectMapper, "今天也要好好照顾自己。");
        assertEquals("今天也要好好照顾自己。", reply.reply());
        assertNull(reply.memoryEntry());
        assertFalse(reply.structured());
    }

    @Test
    void shouldIgnoreEmptyMemoryEntry() {
        CompanionReply reply = CompanionReply.parse(objectMapper, """
                {"reply":"嗯。","memory":{"shouldSave":true,"entry":"   "}}
                """);
        assertNull(reply.memoryEntry());
    }
}
