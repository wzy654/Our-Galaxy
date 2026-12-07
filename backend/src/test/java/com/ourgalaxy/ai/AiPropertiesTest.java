package com.ourgalaxy.ai;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiPropertiesTest {

    @Test
    void shouldFallBackToOfficialUrlWhenConfiguredUrlIsInvalid() {
        AiProperties properties = new AiProperties(
                "test-key", "not-a-url", "deepseek-flash", null, null, 0, 0, 0, 0, 0, 0, 0
        );
        assertEquals("https://api.deepseek.com", properties.resolvedBaseUrl());
        assertTrue(properties.configured());
    }

    @Test
    void shouldRequireServerSideKeyAndModel() {
        AiProperties properties = new AiProperties(
                "", "https://api.deepseek.com", "", null, null, 0, 0, 0, 0, 0, 0, 0
        );
        assertFalse(properties.configured());
    }
}
