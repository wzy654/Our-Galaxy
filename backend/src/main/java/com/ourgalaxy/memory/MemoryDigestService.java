package com.ourgalaxy.memory;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.ourgalaxy.user.User;
import com.ourgalaxy.user.UserMapper;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 读取当前情侣空间的真实回忆，为 AI 伴侣生成可注入的上下文摘要。
 */
@Service
public class MemoryDigestService {

    private static final int EXCERPT_LENGTH = 120;

    private final MemoryEventMapper memoryMapper;
    private final MemoryTagMapper tagMapper;
    private final UserMapper userMapper;

    public MemoryDigestService(
            MemoryEventMapper memoryMapper,
            MemoryTagMapper tagMapper,
            UserMapper userMapper
    ) {
        this.memoryMapper = memoryMapper;
        this.tagMapper = tagMapper;
        this.userMapper = userMapper;
    }

    /**
     * 按事件日期倒序读取最近的回忆，并附带标签与记录者，便于 AI 引用真实经历。
     */
    public List<MemoryDigest> recentDigests(Long coupleId, int limit) {
        if (coupleId == null || limit <= 0) {
            return List.of();
        }
        List<MemoryEvent> memories = memoryMapper.selectList(Wrappers.<MemoryEvent>lambdaQuery()
                .eq(MemoryEvent::getCoupleId, coupleId)
                .orderByDesc(MemoryEvent::getEventDate, MemoryEvent::getId)
                .last("LIMIT " + limit));
        if (memories.isEmpty()) {
            return List.of();
        }

        List<Long> memoryIds = memories.stream().map(MemoryEvent::getId).toList();
        Map<Long, List<String>> tags = new LinkedHashMap<>();
        for (MemoryTag tag : tagMapper.selectList(Wrappers.<MemoryTag>lambdaQuery()
                .eq(MemoryTag::getCoupleId, coupleId)
                .in(MemoryTag::getMemoryId, memoryIds)
                .orderByAsc(MemoryTag::getId))) {
            tags.computeIfAbsent(tag.getMemoryId(), key -> new ArrayList<>()).add(tag.getName());
        }

        Map<Long, String> creators = new LinkedHashMap<>();
        for (MemoryEvent memory : memories) {
            if (memory.getCreatorId() == null || creators.containsKey(memory.getCreatorId())) {
                continue;
            }
            User creator = userMapper.selectById(memory.getCreatorId());
            creators.put(memory.getCreatorId(), creator == null ? null : creator.getNickname());
        }

        return memories.stream()
                .map(memory -> new MemoryDigest(
                        memory.getId(),
                        memory.getEventDate(),
                        memory.getTitle(),
                        memory.getLocationName(),
                        List.copyOf(tags.getOrDefault(memory.getId(), List.of())),
                        creators.get(memory.getCreatorId()),
                        excerpt(memory.getContent())
                ))
                .toList();
    }

    private static String excerpt(String content) {
        if (content == null || content.isBlank()) {
            return "";
        }
        String normalized = content.replaceAll("\\s+", " ").trim();
        if (normalized.length() <= EXCERPT_LENGTH) {
            return normalized;
        }
        return normalized.substring(0, EXCERPT_LENGTH).trim() + "…";
    }
}
