package com.ourgalaxy.ai;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ourgalaxy.ai.client.CompanionModelClient;
import com.ourgalaxy.ai.client.LlmMessage;
import com.ourgalaxy.ai.client.ModelCompletion;
import com.ourgalaxy.ai.dto.AiConversationVO;
import com.ourgalaxy.ai.dto.AiMessageVO;
import com.ourgalaxy.ai.dto.AiPartnerVO;
import com.ourgalaxy.ai.dto.AiProfileRevisionVO;
import com.ourgalaxy.ai.dto.AiProfileVO;
import com.ourgalaxy.ai.dto.CompanionVO;
import com.ourgalaxy.ai.dto.SendMessageRequest;
import com.ourgalaxy.ai.dto.SendMessageResponse;
import com.ourgalaxy.ai.dto.UpdateProfileRequest;
import com.ourgalaxy.common.exception.BusinessException;
import com.ourgalaxy.memory.MemoryDigest;
import com.ourgalaxy.memory.MemoryDigestService;
import com.ourgalaxy.space.CoupleMember;
import com.ourgalaxy.space.CoupleMemberMapper;
import com.ourgalaxy.space.SpaceService;
import com.ourgalaxy.user.User;
import com.ourgalaxy.user.UserMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

@Service
public class AiService {

    private static final Logger log = LoggerFactory.getLogger(AiService.class);
    private static final String PROVIDER = "deepseek";
    private static final String FEATURE = "COMMUNICATION";

    private final AiProfileMapper profileMapper;
    private final AiProfileRevisionMapper revisionMapper;
    private final AiConversationMapper conversationMapper;
    private final AiMessageMapper messageMapper;
    private final AiRecordMapper recordMapper;
    private final SpaceService spaceService;
    private final MemoryDigestService memoryDigestService;
    private final CoupleMemberMapper memberMapper;
    private final UserMapper userMapper;
    private final CompanionModelClient modelClient;
    private final AiProperties properties;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;
    private final Map<Long, ReentrantLock> sendLocks = new ConcurrentHashMap<>();

    public AiService(
            AiProfileMapper profileMapper,
            AiProfileRevisionMapper revisionMapper,
            AiConversationMapper conversationMapper,
            AiMessageMapper messageMapper,
            AiRecordMapper recordMapper,
            SpaceService spaceService,
            MemoryDigestService memoryDigestService,
            CoupleMemberMapper memberMapper,
            UserMapper userMapper,
            CompanionModelClient modelClient,
            AiProperties properties,
            ObjectMapper objectMapper,
            PlatformTransactionManager transactionManager
    ) {
        this.profileMapper = profileMapper;
        this.revisionMapper = revisionMapper;
        this.conversationMapper = conversationMapper;
        this.messageMapper = messageMapper;
        this.recordMapper = recordMapper;
        this.spaceService = spaceService;
        this.memoryDigestService = memoryDigestService;
        this.memberMapper = memberMapper;
        this.userMapper = userMapper;
        this.modelClient = modelClient;
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public CompanionVO getCompanion(Long userId) {
        Long coupleId = requireSpace(userId);
        return transactionTemplate.execute(status -> {
            AiPartnerVO partner = findPartner(coupleId, userId);
            AiProfile profile = getOrCreateProfile(coupleId, userId, partner);
            AiConversation conversation = getOrCreateConversation(coupleId, userId);
            int sharedMemoryCount = memoryDigestService.recentDigests(
                    coupleId,
                    properties.maxSharedMemories()
            ).size();
            return new CompanionVO(
                    toProfileVO(profile),
                    toConversationVO(conversation, partner, sharedMemoryCount)
            );
        });
    }

    public AiProfileVO updateProfile(Long userId, UpdateProfileRequest request) {
        Long coupleId = requireSpace(userId);
        String content = request.content().strip();
        if (content.indexOf('\u0000') >= 0) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "档案包含不允许的字符");
        }
        if (content.length() > properties.maxProfileChars()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "档案内容超出长度限制");
        }

        return transactionTemplate.execute(status -> {
            AiProfile profile = findProfile(coupleId, userId);
            if (!profile.getVersion().equals(request.version())) {
                throw new BusinessException(HttpStatus.CONFLICT, "档案已在其他窗口更新，请刷新后重试");
            }
            if (content.equals(profile.getContentMd())) {
                return toProfileVO(profile);
            }

            int newVersion = profile.getVersion() + 1;
            int updated = updateProfileContent(profile.getId(), profile.getVersion(), content, newVersion);
            if (updated != 1) {
                throw new BusinessException(HttpStatus.CONFLICT, "档案已在其他窗口更新，请刷新后重试");
            }
            insertRevision(profile, newVersion, content, "MANUAL", "手动编辑档案");
            return toProfileVO(findProfile(coupleId, userId));
        });
    }

    public AiProfileVO restoreRevision(Long userId, int version) {
        Long coupleId = requireSpace(userId);
        return transactionTemplate.execute(status -> {
            AiProfile profile = findProfile(coupleId, userId);
            AiProfileRevision revision = revisionMapper.selectOne(Wrappers.<AiProfileRevision>lambdaQuery()
                    .eq(AiProfileRevision::getProfileId, profile.getId())
                    .eq(AiProfileRevision::getVersion, version));
            if (revision == null) {
                throw new BusinessException(HttpStatus.NOT_FOUND, "档案版本不存在");
            }
            if (profile.getVersion().equals(version)) {
                return toProfileVO(profile);
            }

            int newVersion = profile.getVersion() + 1;
            int updated = updateProfileContent(profile.getId(), profile.getVersion(), revision.getContentMd(), newVersion);
            if (updated != 1) {
                throw new BusinessException(HttpStatus.CONFLICT, "档案已在其他窗口更新，请刷新后重试");
            }
            insertRevision(profile, newVersion, revision.getContentMd(), "MANUAL", "回滚至版本 " + version);
            return toProfileVO(findProfile(coupleId, userId));
        });
    }

    public AiConversationVO resetConversation(Long userId) {
        Long coupleId = requireSpace(userId);
        return transactionTemplate.execute(status -> {
            AiConversation conversation = getOrCreateConversation(coupleId, userId);
            messageMapper.delete(Wrappers.<AiMessage>lambdaQuery()
                    .eq(AiMessage::getConversationId, conversation.getId()));
            conversation.setTitle("新的对话");
            conversation.setUpdateTime(LocalDateTime.now(ZoneOffset.UTC));
            conversationMapper.updateById(conversation);
            return toConversationVO(conversation, findPartner(coupleId, userId));
        });
    }

    public SendMessageResponse sendMessage(Long userId, SendMessageRequest request) {
        ReentrantLock lock = sendLocks.computeIfAbsent(userId, ignored -> new ReentrantLock());
        if (!lock.tryLock()) {
            throw new BusinessException(HttpStatus.CONFLICT, "上一条消息还在生成，请稍候");
        }

        try {
            Long coupleId = requireSpace(userId);
            if (!properties.configured()) {
                throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "AI 服务尚未配置，请先设置服务端模型密钥");
            }

            PreparedTurn turn = transactionTemplate.execute(status -> prepareTurn(coupleId, userId, request.content().strip()));
            if (turn == null) {
                throw new BusinessException(HttpStatus.INTERNAL_SERVER_ERROR, "对话初始化失败");
            }

            long startedAt = System.nanoTime();
            try {
                ModelCompletion completion = modelClient.complete(turn.messages());
                CompanionReply reply = CompanionReply.parse(objectMapper, completion.content());
                if (reply.reply().isBlank()) {
                    throw new BusinessException(HttpStatus.BAD_GATEWAY, "AI 没有返回有效回复");
                }
                long latencyMs = elapsedMillis(startedAt);
                return transactionTemplate.execute(status -> finishTurn(
                        turn, reply, completion.totalTokens(), latencyMs, LocalDate.now(ZoneOffset.UTC)
                ));
            } catch (BusinessException exception) {
                long latencyMs = elapsedMillis(startedAt);
                transactionTemplate.executeWithoutResult(status -> markFailed(
                        turn.recordId(), latencyMs, exception.getMessage()
                ));
                throw exception;
            } catch (RuntimeException exception) {
                long latencyMs = elapsedMillis(startedAt);
                log.error("AI companion turn failed", exception);
                transactionTemplate.executeWithoutResult(status -> markFailed(
                        turn.recordId(), latencyMs, "AI 服务处理失败"
                ));
                throw new BusinessException(HttpStatus.INTERNAL_SERVER_ERROR, "AI 服务处理失败，请稍后重试");
            }
        } finally {
            lock.unlock();
        }
    }

    private PreparedTurn prepareTurn(Long coupleId, Long userId, String content) {
        AiPartnerVO partner = findPartner(coupleId, userId);
        AiProfile profile = getOrCreateProfile(coupleId, userId, partner);
        AiConversation conversation = getOrCreateConversation(coupleId, userId);

        List<AiMessage> recentDescending = messageMapper.selectList(Wrappers.<AiMessage>lambdaQuery()
                .eq(AiMessage::getConversationId, conversation.getId())
                .orderByDesc(AiMessage::getId)
                .last("LIMIT " + properties.maxContextMessages()));
        Collections.reverse(recentDescending);
        List<LlmMessage> history = recentDescending.stream()
                .map(message -> new LlmMessage(
                        "USER".equals(message.getRole()) ? "user" : "assistant",
                        message.getContent()
                ))
                .toList();

        AiMessage userMessage = insertMessage(
                conversation.getId(), coupleId, userId, "USER", content, profile.getVersion()
        );
        List<MemoryDigest> sharedMemories = memoryDigestService.recentDigests(
                coupleId,
                properties.maxSharedMemories()
        );
        List<LlmMessage> messages = CompanionPromptFactory.buildMessages(
                profile.getContentMd(),
                currentUserName(userId),
                partner == null ? "尚未加入" : partner.nickname(),
                LocalDate.now(ZoneOffset.UTC),
                sharedMemories,
                history,
                content,
                properties.maxContextMessages(),
                properties.maxContextChars()
        );

        AiRecord record = new AiRecord();
        record.setCoupleId(coupleId);
        record.setUserId(userId);
        record.setFeature(FEATURE);
        record.setProvider(PROVIDER);
        record.setModel(properties.model());
        record.setStatus("PENDING");
        record.setPrompt(serializeMessages(messages));
        recordMapper.insert(record);

        return new PreparedTurn(
                coupleId,
                userId,
                conversation.getId(),
                profile.getId(),
                profile.getVersion(),
                userMessage.getId(),
                record.getId(),
                messages
        );
    }

    private SendMessageResponse finishTurn(
            PreparedTurn turn,
            CompanionReply reply,
            int tokenUsage,
            long latencyMs,
            LocalDate date
    ) {
        AiProfile profile = profileMapper.selectById(turn.profileId());
        if (profile == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "AI 档案不存在");
        }

        int profileVersion = profile.getVersion();
        boolean profileUpdated = false;
        String notice = reply.structured() ? null : "本次回复未形成结构化记忆";
        if (reply.memoryEntry() != null) {
            if (!profile.getVersion().equals(turn.profileVersion())) {
                notice = "档案已在其他窗口更新，本次记忆未写入";
            } else {
                String updatedContent = MarkdownMemoryUpdater.append(
                        profile.getContentMd(),
                        reply.memoryEntry(),
                        date,
                        properties.maxMemoryEntries(),
                        properties.maxProfileChars()
                );
                if (updatedContent.equals(profile.getContentMd())) {
                    notice = "这条信息已在长期记忆中，或档案空间不足";
                } else {
                    int newVersion = profile.getVersion() + 1;
                    int updated = updateProfileContent(profile.getId(), profile.getVersion(), updatedContent, newVersion);
                    if (updated == 1) {
                        insertRevision(profile, newVersion, updatedContent, "AI", "对话记忆：" + truncate(reply.memoryEntry(), 80));
                        profileVersion = newVersion;
                        profileUpdated = true;
                    } else {
                        notice = "档案已在其他窗口更新，本次记忆未写入";
                    }
                }
            }
        }

        AiMessage assistantMessage = insertMessage(
                turn.conversationId(), turn.coupleId(), turn.userId(), "ASSISTANT", reply.reply(), profileVersion
        );
        AiRecord record = recordMapper.selectById(turn.recordId());
        record.setStatus("SUCCESS");
        record.setResponse(reply.reply());
        record.setTokenUsage(tokenUsage);
        record.setLatencyMs(latencyMs);
        record.setUpdateTime(LocalDateTime.now(ZoneOffset.UTC));
        recordMapper.updateById(record);

        return new SendMessageResponse(
                toMessageVO(messageMapper.selectById(turn.userMessageId())),
                toMessageVO(assistantMessage),
                profileVersion,
                profileUpdated,
                notice
        );
    }

    private void markFailed(Long recordId, long latencyMs, String message) {
        AiRecord record = recordMapper.selectById(recordId);
        if (record == null) return;
        record.setStatus("FAILED");
        record.setErrorMessage(truncate(message, 1000));
        record.setLatencyMs(latencyMs);
        record.setUpdateTime(LocalDateTime.now(ZoneOffset.UTC));
        recordMapper.updateById(record);
    }

    private AiProfile getOrCreateProfile(Long coupleId, Long userId, AiPartnerVO partner) {
        AiProfile profile = findProfile(coupleId, userId);
        if (profile != null) {
            if (profile.getVersion().equals(1)) {
                insertRevision(profile, 1, profile.getContentMd(), "INITIAL", "初始档案");
            }
            return profile;
        }

        profile = new AiProfile();
        profile.setCoupleId(coupleId);
        profile.setUserId(userId);
        profile.setContentMd(CompanionPromptFactory.defaultProfile(
                currentUserName(userId), partner == null ? "尚未加入" : partner.nickname()
        ));
        profile.setVersion(1);
        profileMapper.insertIfAbsent(profile);
        profile = findProfile(coupleId, userId);
        insertRevision(profile, 1, profile.getContentMd(), "INITIAL", "初始档案");
        return profile;
    }

    private AiConversation getOrCreateConversation(Long coupleId, Long userId) {
        AiConversation conversation = findConversation(coupleId, userId);
        if (conversation != null) return conversation;

        conversation = new AiConversation();
        conversation.setCoupleId(coupleId);
        conversation.setUserId(userId);
        conversation.setTitle("我们的对话");
        conversationMapper.insertIfAbsent(conversation);
        return findConversation(coupleId, userId);
    }

    private AiMessage insertMessage(
            Long conversationId,
            Long coupleId,
            Long userId,
            String role,
            String content,
            int profileVersion
    ) {
        AiMessage message = new AiMessage();
        message.setConversationId(conversationId);
        message.setCoupleId(coupleId);
        message.setUserId(userId);
        message.setRole(role);
        message.setContent(content);
        message.setProfileVersion(profileVersion);
        messageMapper.insert(message);
        return message;
    }

    private void insertRevision(AiProfile profile, int version, String content, String source, String reason) {
        AiProfileRevision revision = new AiProfileRevision();
        revision.setProfileId(profile.getId());
        revision.setCoupleId(profile.getCoupleId());
        revision.setUserId(profile.getUserId());
        revision.setVersion(version);
        revision.setContentMd(content);
        revision.setSource(source);
        revision.setReason(truncate(reason, 255));
        revisionMapper.insertIfAbsent(revision);
    }

    private int updateProfileContent(Long profileId, int expectedVersion, String content, int newVersion) {
        return profileMapper.update(null, Wrappers.<AiProfile>lambdaUpdate()
                .set(AiProfile::getContentMd, content)
                .set(AiProfile::getVersion, newVersion)
                .set(AiProfile::getUpdateTime, LocalDateTime.now(ZoneOffset.UTC))
                .eq(AiProfile::getId, profileId)
                .eq(AiProfile::getVersion, expectedVersion)
                .eq(AiProfile::getDeleted, 0));
    }

    private AiProfile findProfile(Long coupleId, Long userId) {
        return profileMapper.selectOne(Wrappers.<AiProfile>lambdaQuery()
                .eq(AiProfile::getCoupleId, coupleId)
                .eq(AiProfile::getUserId, userId));
    }

    private AiConversation findConversation(Long coupleId, Long userId) {
        return conversationMapper.selectOne(Wrappers.<AiConversation>lambdaQuery()
                .eq(AiConversation::getCoupleId, coupleId)
                .eq(AiConversation::getUserId, userId));
    }

    private AiPartnerVO findPartner(Long coupleId, Long userId) {
        CoupleMember member = memberMapper.selectOne(Wrappers.<CoupleMember>lambdaQuery()
                .eq(CoupleMember::getCoupleId, coupleId)
                .ne(CoupleMember::getUserId, userId)
                .orderByAsc(CoupleMember::getJoinedAt, CoupleMember::getId)
                .last("LIMIT 1"));
        if (member == null) return null;
        User user = userMapper.selectById(member.getUserId());
        if (user == null) return null;
        return new AiPartnerVO(user.getId(), user.getNickname(), user.getAvatarFileId());
    }

    private AiProfileVO toProfileVO(AiProfile profile) {
        List<AiProfileRevision> revisions = revisionMapper.selectList(Wrappers.<AiProfileRevision>lambdaQuery()
                .eq(AiProfileRevision::getProfileId, profile.getId())
                .orderByDesc(AiProfileRevision::getVersion)
                .last("LIMIT 20"));
        List<AiProfileRevisionVO> revisionVOs = revisions.stream()
                .map(revision -> new AiProfileRevisionVO(
                        revision.getVersion(), revision.getSource(), revision.getReason(), revision.getCreateTime()
                ))
                .toList();
        return new AiProfileVO(
                profile.getId(), profile.getContentMd(), profile.getVersion(), profile.getUpdateTime(), revisionVOs
        );
    }

    private AiConversationVO toConversationVO(AiConversation conversation, AiPartnerVO partner) {
        return toConversationVO(conversation, partner, 0);
    }

    private AiConversationVO toConversationVO(
            AiConversation conversation,
            AiPartnerVO partner,
            int sharedMemoryCount
    ) {
        List<AiMessage> descending = messageMapper.selectList(Wrappers.<AiMessage>lambdaQuery()
                .eq(AiMessage::getConversationId, conversation.getId())
                .orderByDesc(AiMessage::getId)
                .last("LIMIT 100"));
        Collections.reverse(descending);
        return new AiConversationVO(
                conversation.getId(),
                conversation.getTitle(),
                partner,
                descending.stream().map(AiService::toMessageVO).toList(),
                properties.configured(),
                sharedMemoryCount
        );
    }

    private static AiMessageVO toMessageVO(AiMessage message) {
        return new AiMessageVO(
                message.getId(), message.getRole(), message.getContent(),
                message.getProfileVersion(), message.getCreateTime()
        );
    }

    private Long requireSpace(Long userId) {
        Long coupleId = spaceService.currentCoupleId(userId);
        spaceService.requireMember(userId, coupleId);
        return coupleId;
    }

    private String currentUserName(Long userId) {
        User user = userMapper.selectById(userId);
        return user == null ? "你" : user.getNickname();
    }

    private String serializeMessages(List<LlmMessage> messages) {
        try {
            return objectMapper.writeValueAsString(messages);
        } catch (IOException exception) {
            throw new BusinessException(HttpStatus.INTERNAL_SERVER_ERROR, "AI 对话记录构造失败");
        }
    }

    private static long elapsedMillis(long startedAt) {
        return (System.nanoTime() - startedAt) / 1_000_000;
    }

    private static String truncate(String value, int maxLength) {
        if (value == null) return null;
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }

    private record PreparedTurn(
            Long coupleId,
            Long userId,
            Long conversationId,
            Long profileId,
            Integer profileVersion,
            Long userMessageId,
            Long recordId,
            List<LlmMessage> messages
    ) {
    }
}
