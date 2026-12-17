package com.ourgalaxy.capsule;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.ourgalaxy.common.exception.BusinessException;
import com.ourgalaxy.file.FileMapper;
import com.ourgalaxy.file.FileObject;
import com.ourgalaxy.file.FileService;
import com.ourgalaxy.memory.MemoryService;
import com.ourgalaxy.memory.dto.MemoryRequest;
import com.ourgalaxy.memory.dto.MemoryVO;
import com.ourgalaxy.space.SpaceService;
import org.springframework.transaction.annotation.Isolation;
import com.ourgalaxy.space.dto.MemberVO;
import com.ourgalaxy.space.dto.SpaceVO;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;

@Service
@RequiredArgsConstructor
public class CapsuleService {
    private final CapsuleMapper capsules;
    private final SpaceService spaces;
    private final FileService files;
    private final FileMapper fileMapper;
    private final MemoryService memories;

    private Long currentSpace(Long userId) {
        Long id = spaces.currentCoupleId(userId);
        spaces.requireMember(userId, id);
        return id;
    }

    public CapsuleView.Mailbox list(Long userId) {
        List<CapsuleView> items = capsules.mailbox(currentSpace(userId), userId).stream()
                .map(item -> CapsuleView.of(item, userId)).toList();
        return new CapsuleView.Mailbox(Instant.now(), items);
    }

    @Transactional
    public CapsuleView seal(Long userId, CapsuleRequest request, List<MultipartFile> photos) {
        SpaceVO space = spaces.currentSpace(userId);
        if (space == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "请先创建或加入空间");
        }
        Instant openAt = request.openAt().truncatedTo(ChronoUnit.MICROS);
        if (!openAt.isAfter(Instant.now()) || !openAt.isBefore(Instant.parse("+10000-01-01T00:00:00Z"))) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "请选择有效的未来开启时间");
        }
        if (photos.size() > 3 || photos.stream().mapToLong(MultipartFile::getSize).sum() > 10 * 1024 * 1024) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "最多附 3 张照片，合计不超过 10 MB");
        }
        Long recipient = switch (request.recipient()) {
            case SELF -> userId;
            case BOTH -> null;
            case PARTNER -> space.members().stream().map(MemberVO::userId)
                    .filter(id -> !id.equals(userId)).findFirst()
                    .orElseThrow(() -> new BusinessException(HttpStatus.CONFLICT, "伴侣还没有加入空间"));
        };

        if (request.jointOpening() && request.recipient() != CapsuleRequest.Recipient.BOTH) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "只有写给我们的信可以共同拆封");
        }
        if (request.jointOpening() && space.memberCount() < 2) {
            throw new BusinessException(HttpStatus.CONFLICT, "伴侣加入后才能选择共同拆封");
        }
        if (request.replyToId() != null) {
            Capsule original = capsules.selectOne(Wrappers.<Capsule>lambdaQuery()
                    .eq(Capsule::getCoupleId, space.id()).eq(Capsule::getId, request.replyToId()));
            if (original == null || !original.readable(userId, LocalDateTime.now(ZoneOffset.UTC))) {
                throw notFound();
            }
            // Shared letters stay shared. Personal replies go back only to the original author.
            Long expected = original.getRecipientUserId() == null ? null : original.getCreatorId();
            if (!java.util.Objects.equals(expected, recipient)) {
                throw new BusinessException(HttpStatus.BAD_REQUEST, "回信的收信人必须与原信匹配");
            }
        }
        Capsule item = new Capsule();
        item.setReplyToId(request.replyToId());
        item.setJointOpening(request.jointOpening());
        item.setCoupleId(space.id());
        item.setCreatorId(userId);
        item.setRecipientUserId(recipient);
        item.setTitle(request.title().strip());
        item.setContent(request.content().strip());
        item.setOpenAt(LocalDateTime.ofInstant(openAt, ZoneOffset.UTC));
        item.setStatus("LOCKED");
        capsules.insert(item);
        for (MultipartFile photo : photos) files.attachToCapsule(item, photo);
        return CapsuleView.of(item, userId);
    }

    public CapsuleView.Detail detail(Long userId, Long id) {
        Capsule item = capsules.selectOne(Wrappers.<Capsule>lambdaQuery()
                .eq(Capsule::getCoupleId, currentSpace(userId)).eq(Capsule::getId, id));
        if (item == null || !(item.isRecipient(userId) || userId.equals(item.getCreatorId()))) {
            throw notFound();
        }
        return view(item, userId, LocalDateTime.now(ZoneOffset.UTC));
    }

    @Transactional
    public CapsuleView.Detail open(Long userId, Long id) {
        Capsule item = capsules.lockForRecipient(id, currentSpace(userId), userId);
        if (item == null) throw notFound();
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
        if (now.isBefore(item.getOpenAt())) {
            throw new BusinessException(HttpStatus.CONFLICT, "还没到开启时间");
        }
        if ("LOCKED".equals(item.getStatus())) {
            // The recipient row is locked. Repeating the first confirmation cannot count twice.
            if (Boolean.TRUE.equals(item.getJointOpening())) {
                if (item.getConfirmedById() == null) {
                    capsules.update(null, Wrappers.<Capsule>lambdaUpdate()
                            .eq(Capsule::getId, id).eq(Capsule::getCoupleId, item.getCoupleId())
                            .set(Capsule::getConfirmedById, userId)
                            .set(Capsule::getUpdateTime, now));
                    item.setConfirmedById(userId);
                }
                if (userId.equals(item.getConfirmedById())) return view(item, userId, now);
            }
            item.setOpenedAt(now);
            item.setOpenedById(userId);
            item.setStatus("OPENED");
            capsules.update(null, Wrappers.<Capsule>lambdaUpdate()
                    .eq(Capsule::getId, id)
                    .eq(Capsule::getCoupleId, item.getCoupleId())
                    .set(Capsule::getStatus, item.getStatus())
                    .set(Capsule::getOpenedAt, now)
                    .set(Capsule::getOpenedById, userId)
                    .set(Capsule::getUpdateTime, now));
        }
        return view(item, userId, now);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public MemoryVO share(Long userId, Long id, int utcOffsetMinutes) {
        Capsule item = capsules.lockForRecipient(id, currentSpace(userId), userId);
        if (item == null) throw notFound();
        if (!item.readable(userId, LocalDateTime.now(ZoneOffset.UTC))) {
            throw new BusinessException(HttpStatus.CONFLICT, "拆封后才能保存为共同回忆");
        }
        // Serialize both members' requests. A retry returns the existing, possibly edited memory.
        Long existing = linkedMemory(item);
        if (existing != null) return memories.get(userId, existing);
        List<Long> copies = photoIds(item).stream()
                .map(fileId -> files.copyCapsulePhoto(userId, id, fileId)).toList();
        MemoryVO result = memories.create(userId, new MemoryRequest(null, item.getTitle(), item.getContent(),
                item.getOpenedAt().plusMinutes(utcOffsetMinutes).toLocalDate(), null, null, null,
                null, null, null, "GOLDEN", List.of("时间胶囊"), copies));
        capsules.update(null, Wrappers.<Capsule>lambdaUpdate()
                .eq(Capsule::getId, id).eq(Capsule::getCoupleId, item.getCoupleId())
                .set(Capsule::getMemoryId, result.id()));
        return result;
    }

    private Long linkedMemory(Capsule item) {
        return item.getMemoryId() == null ? null : capsules.activeMemory(item.getMemoryId(), item.getCoupleId());
    }

    private CapsuleView.Detail view(Capsule item, Long userId, LocalDateTime now) {
        CapsuleView summary = CapsuleView.of(item, userId);
        if (!item.readable(userId, now)) return new CapsuleView.Detail(summary, null, null, null);
        return new CapsuleView.Detail(summary, item.getContent(), photoIds(item), linkedMemory(item));
    }

    private List<Long> photoIds(Capsule item) {
        return fileMapper.selectList(Wrappers.<FileObject>lambdaQuery()
                        .select(FileObject::getId)
                        .eq(FileObject::getCoupleId, item.getCoupleId())
                        .eq(FileObject::getPurpose, "CAPSULE")
                        .eq(FileObject::getCapsuleId, item.getId())
                        .orderByAsc(FileObject::getId))
                .stream().map(FileObject::getId).toList();
    }

    private BusinessException notFound() {
        return new BusinessException(HttpStatus.NOT_FOUND, "胶囊不存在或无权访问");
    }
}
