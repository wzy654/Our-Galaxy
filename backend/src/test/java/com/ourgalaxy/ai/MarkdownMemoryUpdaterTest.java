package com.ourgalaxy.ai;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MarkdownMemoryUpdaterTest {

    @Test
    void shouldPreserveStaticSectionsAndAppendDynamicMemory() {
        String source = """
                # 伴侣档案

                ## 性格
                温柔而真诚

                ## 动态记忆
                - [2026-11-01] 喜欢猫

                ## 后续内容
                这段文字应该保留
                """;

        String updated = MarkdownMemoryUpdater.append(
                source, "喜欢在雨天喝热可可", LocalDate.of(2026, 11, 26), 30, 20_000
        );

        assertTrue(updated.contains("温柔而真诚"));
        assertTrue(updated.contains("- [2026-11-01] 喜欢猫"));
        assertTrue(updated.contains("- [2026-11-26] 喜欢在雨天喝热可可"));
        assertTrue(updated.contains("## 后续内容"));
        assertTrue(updated.contains("这段文字应该保留"));
    }

    @Test
    void shouldNotDuplicateExistingMemory() {
        String source = "# 档案\n\n## 动态记忆\n- [2026-11-26] 喜欢猫\n";
        String updated = MarkdownMemoryUpdater.append(
                source, " 喜欢猫 ", LocalDate.of(2026, 11, 26), 30, 20_000
        );
        assertEquals(source, updated);
    }

    @Test
    void shouldKeepOnlyNewestEntriesWhenLimitIsReached() {
        String source = """
                ## 动态记忆
                - [2026-11-01] 第一条
                - [2026-11-02] 第二条
                """;
        String updated = MarkdownMemoryUpdater.append(
                source, "第三条", LocalDate.of(2026, 11, 3), 2, 20_000
        );

        assertFalse(updated.contains("第一条"));
        assertTrue(updated.contains("第二条"));
        assertTrue(updated.contains("第三条"));
    }

    @Test
    void shouldRejectUpdateThatExceedsProfileLimit() {
        String source = "# 档案\n\n## 动态记忆\n";
        String updated = MarkdownMemoryUpdater.append(
                source, "一条很长的记忆", LocalDate.of(2026, 11, 26), 30, 10
        );
        assertEquals(source, updated);
    }

    @Test
    void shouldNormalizeMultilineMemoryIntoSingleLine() {
        String normalized = MarkdownMemoryUpdater.normalizeEntry("- 喜欢\n雨天\t散步");
        assertEquals("喜欢 雨天 散步", normalized);
    }
}
