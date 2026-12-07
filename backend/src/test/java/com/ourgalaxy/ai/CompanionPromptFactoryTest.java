package com.ourgalaxy.ai;

import com.ourgalaxy.ai.client.LlmMessage;
import com.ourgalaxy.memory.MemoryDigest;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CompanionPromptFactoryTest {

    @Test
    void shouldAlwaysIncludeProfileAndCurrentMessage() {
        List<LlmMessage> messages = CompanionPromptFactory.buildMessages(
                "# 档案\n\n## 动态记忆\n喜欢猫",
                "小星",
                "月月",
                LocalDate.of(2026, 11, 26),
                List.of(),
                List.of(new LlmMessage("user", "之前的话题")),
                "现在的话题",
                12,
                10
        );

        assertEquals(3, messages.size());
        assertEquals("system", messages.get(0).role());
        assertTrue(messages.get(0).content().contains("喜欢猫"));
        assertTrue(messages.get(0).content().contains("json"));
        assertEquals("现在的话题", messages.get(messages.size() - 1).content());
    }

    @Test
    void shouldLimitHistoryByMessageCount() {
        List<LlmMessage> history = List.of(
                new LlmMessage("user", "一"),
                new LlmMessage("assistant", "二"),
                new LlmMessage("user", "三")
        );
        List<LlmMessage> messages = CompanionPromptFactory.buildMessages(
                "# 档案", "小星", "月月", LocalDate.now(), List.of(), history, "四", 2, 1_000
        );

        assertEquals(4, messages.size());
        assertEquals("二", messages.get(1).content());
        assertEquals("四", messages.get(3).content());
    }

    @Test
    void shouldIncludeSharedMemoriesInSystemPrompt() {
        List<LlmMessage> messages = CompanionPromptFactory.buildMessages(
                "# 档案",
                "小星",
                "月月",
                LocalDate.of(2026, 11, 26),
                List.of(new MemoryDigest(
                        7L,
                        LocalDate.of(2026, 5, 20),
                        "第一次一起看海",
                        "东海岸",
                        List.of("旅行", "海"),
                        "小星",
                        "那天傍晚我们在海边等到日落。"
                )),
                List.of(),
                "还记得吗",
                12,
                1_000
        );

        String system = messages.get(0).content();
        assertTrue(system.contains("shared_memories"), system);
        assertTrue(system.contains("第一次一起看海"), system);
        assertTrue(system.contains("东海岸"), system);
        assertTrue(system.contains("#旅行"), system);
        assertTrue(system.contains("那天傍晚我们在海边等到日落。"), system);
    }

    @Test
    void shouldNotRenderSharedMemorySectionWhenThereIsNoMemory() {
        List<LlmMessage> messages = CompanionPromptFactory.buildMessages(
                "# 档案", "小星", "月月", LocalDate.now(), List.of(), List.of(), "你好", 12, 1_000
        );

        assertTrue(!messages.get(0).content().contains("shared_memories"), messages.get(0).content());
    }

    @Test
    void shouldCreateReadableDefaultProfile() {
        String profile = CompanionPromptFactory.defaultProfile("小星", "月月");
        assertTrue(profile.contains("小星"));
        assertTrue(profile.contains("月月"));
        assertTrue(profile.contains("## 动态记忆"));
    }
}
