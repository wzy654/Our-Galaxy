package com.ourgalaxy.memory;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.ourgalaxy.common.exception.BusinessException;
import com.ourgalaxy.file.FileObject;
import com.ourgalaxy.file.FileMapper;
import com.ourgalaxy.file.FileService;
import com.ourgalaxy.file.dto.FileVO;
import com.ourgalaxy.memory.dto.MemoryMediaVO;
import com.ourgalaxy.memory.dto.MemoryPositionRequest;
import com.ourgalaxy.memory.dto.MemoryRequest;
import com.ourgalaxy.memory.dto.MemoryOverview;
import com.ourgalaxy.memory.dto.MemoryStar;
import com.ourgalaxy.memory.dto.MemoryVO;
import com.ourgalaxy.space.SpaceService;
import com.ourgalaxy.user.User;
import com.ourgalaxy.user.UserMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class MemoryService {

    private final MemoryEventMapper memoryMapper;
    private final MemoryMediaMapper mediaMapper;
    private final MemoryTagMapper tagMapper;
    private final FileMapper fileMapper;
    private final FileService fileService;
    private final SpaceService spaceService;
    private final UserMapper userMapper;

    public MemoryService(
            MemoryEventMapper memoryMapper,
            MemoryMediaMapper mediaMapper,
            MemoryTagMapper tagMapper,
            FileMapper fileMapper,
            FileService fileService,
            SpaceService spaceService,
            UserMapper userMapper
    ) {
        this.memoryMapper = memoryMapper;
        this.mediaMapper = mediaMapper;
        this.tagMapper = tagMapper;
        this.fileMapper = fileMapper;
        this.fileService = fileService;
        this.spaceService = spaceService;
        this.userMapper = userMapper;
    }

    @Transactional
    public MemoryVO create(Long userId, MemoryRequest request) {
        Long coupleId = requireCouple(userId);

        MemoryEvent memory = new MemoryEvent();
        memory.setCoupleId(coupleId);
        memory.setCreatorId(userId);
        memory.setContentVersion(1);
        applyRequest(memory, request);
        memoryMapper.insert(memory);
        reconcileAssociations(memory, request);
        return get(userId, memory.getId());
    }

    public List<MemoryStar> stars(Long userId) {
        return memoryMapper.stars(requireCouple(userId));
    }

    public List<Long> search(Long userId, String keyword) {
        if (keyword.isBlank() || keyword.length() > 100) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "请输入 1 至 100 个字符");
        }
        return memoryMapper.search(requireCouple(userId), keyword.strip());
    }

    public MemoryOverview overview(Long userId, LocalDate date) {
        Long coupleId = requireCouple(userId);
        long count = memoryMapper.selectCount(Wrappers.<MemoryEvent>lambdaQuery()
                .eq(MemoryEvent::getCoupleId, coupleId));
        List<MemoryOverview.Highlight> highlights = memoryMapper.selectList(Wrappers.<MemoryEvent>lambdaQuery()
                        .select(MemoryEvent::getId, MemoryEvent::getTitle, MemoryEvent::getEventDate)
                        .eq(MemoryEvent::getCoupleId, coupleId)
                        .lt(MemoryEvent::getEventDate, date)
                        .apply("MONTH(event_date) = {0} AND DAY(event_date) = {1}", date.getMonthValue(), date.getDayOfMonth())
                        .orderByDesc(MemoryEvent::getEventDate, MemoryEvent::getId)
                        .last("LIMIT 3"))
                .stream().map(e -> new MemoryOverview.Highlight(e.getId(), e.getTitle(), e.getEventDate())).toList();
        return new MemoryOverview(count, highlights);
    }

    private Long requireCouple(Long userId) {
        Long coupleId = spaceService.currentCoupleId(userId);
        spaceService.requireMember(userId, coupleId);
        return coupleId;
    }

    public List<MemoryVO> list(Long userId) {
        Long coupleId = requireCouple(userId);
        List<MemoryEvent> memories = memoryMapper.selectList(Wrappers.<MemoryEvent>lambdaQuery()
                .eq(MemoryEvent::getCoupleId, coupleId)
                .orderByDesc(MemoryEvent::getEventDate, MemoryEvent::getId));
        return toVOs(memories);
    }

    public MemoryVO get(Long userId, Long memoryId) {
        Long coupleId = requireCouple(userId);
        MemoryEvent memory = findMemory(coupleId, memoryId);
        return toVO(memory);
    }

    @Transactional
    public MemoryVO update(Long userId, Long memoryId, MemoryRequest request) {
        Long coupleId = requireCouple(userId);
        MemoryEvent memory = findMemory(coupleId, memoryId);
        applyRequest(memory, request);
        if (request.contentVersion() == null) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "请重新打开回忆后编辑，缺少版本号");
        }
        // 正文和关联使用同一版本。拖动星星有独立的 PATCH，旧表单不能回写坐标。
        int updated = memoryMapper.update(null, Wrappers.<MemoryEvent>lambdaUpdate()
                .eq(MemoryEvent::getId, memoryId)
                .eq(MemoryEvent::getCoupleId, coupleId)
                .eq(MemoryEvent::getContentVersion, request.contentVersion())
                .set(MemoryEvent::getContentVersion, request.contentVersion() + 1)
                .set(MemoryEvent::getTitle, memory.getTitle())
                .set(MemoryEvent::getContent, memory.getContent())
                .set(MemoryEvent::getEventDate, memory.getEventDate())
                .set(MemoryEvent::getLocationName, memory.getLocationName())
                .set(MemoryEvent::getLatitude, memory.getLatitude())
                .set(MemoryEvent::getLongitude, memory.getLongitude())
                .set(MemoryEvent::getStarType, memory.getStarType())
                .set(MemoryEvent::getUpdateTime, LocalDateTime.now(ZoneOffset.UTC)));
        if (updated == 0) {
            throw new BusinessException(HttpStatus.CONFLICT, "回忆已被修改或删除，请先复制草稿并重新打开");
        }
        reconcileAssociations(memory, request);
        return get(userId, memoryId);
    }

    @Transactional
    public MemoryVO updatePosition(Long userId, Long memoryId, MemoryPositionRequest request) {
        Long coupleId = requireCouple(userId);
        // 只更新坐标三列，避免读-改-写把其它字段的并发修改覆盖掉。
        int updated = memoryMapper.update(null, Wrappers.<MemoryEvent>lambdaUpdate()
                .eq(MemoryEvent::getId, memoryId)
                .eq(MemoryEvent::getCoupleId, coupleId)
                .set(MemoryEvent::getPositionX, request.positionX())
                .set(MemoryEvent::getPositionY, request.positionY())
                .set(MemoryEvent::getPositionZ, request.positionZ())
                .set(MemoryEvent::getUpdateTime, LocalDateTime.now(ZoneOffset.UTC)));
        if (updated == 0) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "回忆不存在或无权访问");
        }
        return get(userId, memoryId);
    }

    @Transactional
    public void delete(Long userId, Long memoryId) {
        Long coupleId = requireCouple(userId);
        findMemory(coupleId, memoryId);
        mediaMapper.delete(Wrappers.<MemoryMedia>lambdaQuery()
                .eq(MemoryMedia::getCoupleId, coupleId)
                .eq(MemoryMedia::getMemoryId, memoryId));
        tagMapper.delete(Wrappers.<MemoryTag>lambdaQuery()
                .eq(MemoryTag::getCoupleId, coupleId)
                .eq(MemoryTag::getMemoryId, memoryId));
        memoryMapper.delete(Wrappers.<MemoryEvent>lambdaQuery()
                .eq(MemoryEvent::getCoupleId, coupleId)
                .eq(MemoryEvent::getId, memoryId));
    }

    private MemoryEvent findMemory(Long coupleId, Long memoryId) {
        MemoryEvent memory = memoryMapper.selectOne(Wrappers.<MemoryEvent>lambdaQuery()
                .eq(MemoryEvent::getId, memoryId)
                .eq(MemoryEvent::getCoupleId, coupleId));
        if (memory == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "回忆不存在或无权访问");
        }
        return memory;
    }

    private void applyRequest(MemoryEvent memory, MemoryRequest request) {
        memory.setTitle(request.title().trim());
        memory.setContent(trimToNull(request.content()));
        memory.setEventDate(request.eventDate());
        memory.setLocationName(trimToNull(request.locationName()));
        if ((request.latitude() == null) != (request.longitude() == null)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "纬度和经度必须同时填写");
        }
        memory.setLatitude(request.latitude());
        memory.setLongitude(request.longitude());
        if ((request.positionX() == null) != (request.positionY() == null)
                || (request.positionX() == null) != (request.positionZ() == null)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "星图位置坐标必须同时填写");
        }
        memory.setPositionX(request.positionX());
        memory.setPositionY(request.positionY());
        memory.setPositionZ(request.positionZ());
        memory.setStarType(request.starType() == null || request.starType().isBlank()
                ? "CLASSIC" : request.starType().trim());
    }

    private void reconcileAssociations(MemoryEvent memory, MemoryRequest request) {
        List<Long> requestedFileIds = request.mediaFileIds() == null ? List.of() : request.mediaFileIds();
        // 注意：不可变 List.of() 的 contains(null) 会抛 NPE，必须用流判断空元素。
        if (requestedFileIds.stream().anyMatch(Objects::isNull)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "图片 ID 不能为空");
        }
        List<Long> fileIds = requestedFileIds.stream().distinct().toList();
        List<MemoryMedia> mediaHistory = mediaMapper.selectHistory(memory.getCoupleId(), memory.getId());

        for (MemoryMedia existing : mediaHistory) {
            if (existing.getDeleted() == 0 && !fileIds.contains(existing.getFileId())) {
                mediaMapper.deleteById(existing.getId());
            }
        }
        for (int i = 0; i < fileIds.size(); i++) {
            Long fileId = fileIds.get(i);
            FileObject file = fileService.requireFile(memory.getCoupleId(), fileId);
            MemoryMedia active = mediaHistory.stream()
                    .filter(item -> item.getDeleted() == 0 && fileId.equals(item.getFileId()))
                    .findFirst()
                    .orElse(null);
            if (active != null) {
                active.setSortOrder(i);
                mediaMapper.updateById(active);
                continue;
            }

            MemoryMedia deleted = mediaHistory.stream()
                    .filter(item -> item.getDeleted() != 0 && fileId.equals(item.getFileId()))
                    .findFirst()
                    .orElse(null);
            if (deleted != null) {
                mediaMapper.restore(deleted.getId(), memory.getCoupleId(), memory.getId(), i);
                continue;
            }

            MemoryMedia media = new MemoryMedia();
            media.setCoupleId(memory.getCoupleId());
            media.setMemoryId(memory.getId());
            media.setFileId(file.getId());
            media.setMediaType(file.getMimeType().startsWith("image/") ? "IMAGE" : "VIDEO");
            media.setSortOrder(i);
            mediaMapper.insert(media);
        }

        Map<String, String> uniqueTags = new LinkedHashMap<>();
        if (request.tags() != null) {
            for (String tag : request.tags()) {
                String normalized = tag.trim();
                uniqueTags.putIfAbsent(normalized.toLowerCase(Locale.ROOT), normalized);
            }
        }
        List<MemoryTag> tagHistory = tagMapper.selectHistory(memory.getCoupleId(), memory.getId());
        Map<String, MemoryTag> activeTags = tagHistory.stream()
                .filter(item -> item.getDeleted() == 0)
                .collect(Collectors.toMap(
                        item -> item.getName().toLowerCase(Locale.ROOT),
                        Function.identity(),
                        (first, second) -> first
                ));

        for (MemoryTag existing : activeTags.values()) {
            if (!uniqueTags.containsKey(existing.getName().toLowerCase(Locale.ROOT))) {
                tagMapper.deleteById(existing.getId());
            }
        }
        for (Map.Entry<String, String> entry : uniqueTags.entrySet()) {
            MemoryTag active = activeTags.get(entry.getKey());
            if (active != null) {
                if (!active.getName().equals(entry.getValue())) {
                    active.setName(entry.getValue());
                    tagMapper.updateById(active);
                }
                continue;
            }

            MemoryTag deleted = tagHistory.stream()
                    .filter(item -> item.getDeleted() != 0
                            && entry.getKey().equals(item.getName().toLowerCase(Locale.ROOT)))
                    .findFirst()
                    .orElse(null);
            if (deleted != null) {
                tagMapper.restore(deleted.getId(), memory.getCoupleId(), memory.getId(), entry.getValue());
                continue;
            }

            MemoryTag memoryTag = new MemoryTag();
            memoryTag.setCoupleId(memory.getCoupleId());
            memoryTag.setMemoryId(memory.getId());
            memoryTag.setName(entry.getValue());
            tagMapper.insert(memoryTag);
        }
    }

    private List<MemoryVO> toVOs(List<MemoryEvent> memories) {
        if (memories.isEmpty()) {
            return List.of();
        }
        List<Long> memoryIds = memories.stream().map(MemoryEvent::getId).toList();
        List<Long> creatorIds = memories.stream().map(MemoryEvent::getCreatorId).distinct().toList();
        Map<Long, User> creators = userMapper.selectBatchIds(creatorIds).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));

        Map<Long, List<String>> tags = tagMapper.selectList(Wrappers.<MemoryTag>lambdaQuery()
                        .eq(MemoryTag::getCoupleId, memories.get(0).getCoupleId())
                        .in(MemoryTag::getMemoryId, memoryIds)
                        .orderByAsc(MemoryTag::getId))
                .stream()
                .collect(Collectors.groupingBy(MemoryTag::getMemoryId,
                        Collectors.mapping(MemoryTag::getName, Collectors.toList())));

        List<MemoryMedia> media = mediaMapper.selectList(Wrappers.<MemoryMedia>lambdaQuery()
                .eq(MemoryMedia::getCoupleId, memories.get(0).getCoupleId())
                .in(MemoryMedia::getMemoryId, memoryIds)
                .orderByAsc(MemoryMedia::getSortOrder, MemoryMedia::getId));
        Map<Long, List<MemoryMediaVO>> mediaGrouped = buildMedia(media);

        return memories.stream()
                .map(memory -> toVO(memory,
                        creators.get(memory.getCreatorId()),
                        tags.getOrDefault(memory.getId(), List.of()),
                        mediaGrouped.getOrDefault(memory.getId(), List.of())))
                .toList();
    }

    private MemoryVO toVO(MemoryEvent memory) {
        List<MemoryTag> tags = tagMapper.selectList(Wrappers.<MemoryTag>lambdaQuery()
                .eq(MemoryTag::getCoupleId, memory.getCoupleId())
                .eq(MemoryTag::getMemoryId, memory.getId())
                .orderByAsc(MemoryTag::getId));
        List<MemoryMedia> media = mediaMapper.selectList(Wrappers.<MemoryMedia>lambdaQuery()
                .eq(MemoryMedia::getCoupleId, memory.getCoupleId())
                .eq(MemoryMedia::getMemoryId, memory.getId())
                .orderByAsc(MemoryMedia::getSortOrder, MemoryMedia::getId));
        User creator = userMapper.selectById(memory.getCreatorId());
        return toVO(
                memory,
                creator,
                tags.stream().map(MemoryTag::getName).toList(),
                buildMedia(media).getOrDefault(memory.getId(), List.of())
        );
    }

    private Map<Long, List<MemoryMediaVO>> buildMedia(List<MemoryMedia> media) {
        if (media.isEmpty()) {
            return Collections.emptyMap();
        }
        List<Long> fileIds = media.stream().map(MemoryMedia::getFileId).distinct().toList();
        Map<Long, FileObject> files = fileMapper.selectBatchIds(fileIds).stream()
                .collect(Collectors.toMap(FileObject::getId, Function.identity()));
        Map<Long, List<MemoryMediaVO>> result = new LinkedHashMap<>();
        for (MemoryMedia item : media) {
            FileObject file = files.get(item.getFileId());
            if (file != null) {
                result.computeIfAbsent(item.getMemoryId(), key -> new ArrayList<>()).add(new MemoryMediaVO(
                        item.getId(), item.getFileId(), item.getSortOrder(), fileService.toVO(file)
                ));
            }
        }
        return result;
    }

    private MemoryVO toVO(
            MemoryEvent memory,
            User creator,
            List<String> tags,
            List<MemoryMediaVO> media
    ) {
        return new MemoryVO(
                memory.getId(),
                memory.getContentVersion(),
                memory.getTitle(),
                memory.getContent(),
                memory.getEventDate(),
                memory.getLocationName(),
                memory.getLatitude(),
                memory.getLongitude(),
                memory.getPositionX(),
                memory.getPositionY(),
                memory.getPositionZ(),
                memory.getStarType(),
                memory.getCreatorId(),
                creator == null ? "未知成员" : creator.getNickname(),
                memory.getCreateTime(),
                memory.getUpdateTime(),
                tags,
                media
        );
    }

    private String trimToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
