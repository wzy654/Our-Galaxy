package com.ourgalaxy.space;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.ourgalaxy.common.exception.BusinessException;
import com.ourgalaxy.space.dto.CreateSpaceRequest;
import com.ourgalaxy.space.dto.InvitationVO;
import com.ourgalaxy.space.dto.JoinSpaceRequest;
import com.ourgalaxy.space.dto.MemberVO;
import com.ourgalaxy.space.dto.SpaceVO;
import com.ourgalaxy.space.dto.UpdateSpaceRequest;
import com.ourgalaxy.user.User;
import com.ourgalaxy.user.UserMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class SpaceService {

    private static final String OWNER = "OWNER";
    private static final String PARTNER = "PARTNER";
    private static final String PENDING = "PENDING";
    private static final String EXPIRED = "EXPIRED";
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    private final CoupleSpaceMapper spaceMapper;
    private final CoupleMemberMapper memberMapper;
    private final CoupleInvitationMapper invitationMapper;
    private final UserMapper userMapper;
    private final int invitationExpireHours;

    public SpaceService(
            CoupleSpaceMapper spaceMapper,
            CoupleMemberMapper memberMapper,
            CoupleInvitationMapper invitationMapper,
            UserMapper userMapper,
            @Value("${app.couple.invitation-expire-hours}") int invitationExpireHours
    ) {
        this.spaceMapper = spaceMapper;
        this.memberMapper = memberMapper;
        this.invitationMapper = invitationMapper;
        this.userMapper = userMapper;
        this.invitationExpireHours = invitationExpireHours;
    }

    @Transactional
    public SpaceVO createSpace(Long userId, CreateSpaceRequest request) {
        requireActiveUser(userId);
        if (findMembership(userId) != null) {
            throw new BusinessException(HttpStatus.CONFLICT, "你已经加入一个情侣空间");
        }

        CoupleSpace space = new CoupleSpace();
        space.setName(request.name().trim());
        space.setAnniversaryDate(request.anniversaryDate());
        space.setDescription(trimToNull(request.description()));
        space.setCreatedBy(userId);
        spaceMapper.insert(space);

        CoupleMember owner = new CoupleMember();
        owner.setCoupleId(space.getId());
        owner.setUserId(userId);
        owner.setRole(OWNER);
        owner.setJoinedAt(LocalDateTime.now(ZoneOffset.UTC));
        memberMapper.insert(owner);

        return toVO(space, owner);
    }

    /**
     * 更新当前用户所在空间的名称、纪念日与简介。
     *
     * <p>纪念日属于两人共同的信息，因此空间内任一成员都可以修改；
     * 用户只能操作自己所在的唯一空间。</p>
     */
    @Transactional
    public SpaceVO updateSpace(Long userId, Long spaceId, UpdateSpaceRequest request) {
        CoupleMember membership = findMembership(userId);
        if (membership == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "请先创建或加入情侣空间");
        }
        if (!membership.getCoupleId().equals(spaceId)) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "宇宙不存在或无权访问");
        }

        CoupleSpace space = spaceMapper.selectByIdForUpdate(spaceId);
        if (space == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "宇宙不存在或无权访问");
        }

        space.setName(request.name().trim());
        space.setAnniversaryDate(request.anniversaryDate());
        space.setDescription(trimToNull(request.description()));
        spaceMapper.updateById(space);

        return toVO(space, membership);
    }

    public SpaceVO currentSpace(Long userId) {
        CoupleMember membership = findMembership(userId);
        if (membership == null) {
            return null;
        }
        CoupleSpace space = spaceMapper.selectById(membership.getCoupleId());
        if (space == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "情侣空间不存在");
        }
        return toVO(space, membership);
    }

    // 等到空间锁后，成员数和邀请码必须读取刚提交的状态。
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public InvitationVO createInvitation(Long userId) {
        CoupleMember currentMembership = findMembership(userId);
        CoupleMember membership = requireMember(userId, currentMembership == null
                ? null : currentMembership.getCoupleId());
        if (!OWNER.equals(membership.getRole())) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "只有空间所有者可以生成邀请码");
        }

        CoupleSpace space = spaceMapper.selectByIdForUpdate(membership.getCoupleId());
        if (space == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "情侣空间不存在");
        }
        if (countMembers(space.getId()) >= 2) {
            throw new BusinessException(HttpStatus.CONFLICT, "空间已满，无法继续邀请");
        }

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        // 先把已过期但仍是 PENDING 的邀请码置为 EXPIRED，避免过期记录长期堆积、
        // 也让状态字段与实际语义保持一致。
        invitationMapper.expirePendingInvitations(space.getId(), now);

        List<CoupleInvitation> pending = invitationMapper.selectList(Wrappers.<CoupleInvitation>lambdaQuery()
                .eq(CoupleInvitation::getCoupleId, space.getId())
                .eq(CoupleInvitation::getStatus, PENDING)
                .gt(CoupleInvitation::getExpiresAt, now)
                .orderByDesc(CoupleInvitation::getCreateTime));
        if (!pending.isEmpty()) {
            return toInvitationVO(pending.get(0));
        }

        CoupleInvitation invitation = new CoupleInvitation();
        invitation.setCoupleId(space.getId());
        invitation.setInviterId(userId);
        invitation.setCode(generateCode());
        invitation.setStatus(PENDING);
        invitation.setExpiresAt(now.plusHours(invitationExpireHours));
        invitationMapper.insert(invitation);
        // 回读一次再返回：DATETIME(6) 对纳秒的舍入规则与内存值不同，
        // 直接返回内存对象会让同一邀请码两次查询得到不同的 expiresAt。
        return toInvitationVO(invitationMapper.selectById(invitation.getId()));
    }

    /**
     * 作废当前空间的邀请码。邀请码泄露后可以立即失效，防止被他人占用。
     */
    @Transactional
    public void revokeInvitation(Long userId) {
        CoupleMember currentMembership = findMembership(userId);
        CoupleMember membership = requireMember(userId, currentMembership == null
                ? null : currentMembership.getCoupleId());
        if (!OWNER.equals(membership.getRole())) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "只有空间所有者可以作废邀请码");
        }

        // 与 createInvitation / joinSpace 保持一致的加锁顺序：先锁 space，再动 invitation。
        CoupleSpace space = spaceMapper.selectByIdForUpdate(membership.getCoupleId());
        if (space == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "情侣空间不存在");
        }

        int revoked = invitationMapper.revokePendingInvitations(membership.getCoupleId());
        if (revoked == 0) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "没有可作废的邀请码");
        }
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public SpaceVO joinSpace(Long userId, JoinSpaceRequest request) {
        requireActiveUser(userId);
        if (findMembership(userId) != null) {
            throw new BusinessException(HttpStatus.CONFLICT, "你已经加入一个情侣空间");
        }

        String code = request.code().trim().toUpperCase();

        // 先无锁读出邀请码所属空间，再按「space -> invitation」的固定顺序加锁。
        // 之前这里先锁 invitation 再锁 space，与 createInvitation 的顺序相反，
        // 两个操作并发时会交叉持锁触发 MySQL 死锁。
        CoupleInvitation preview = invitationMapper.selectByCode(code);
        if (preview == null) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "邀请码无效或已过期");
        }

        CoupleSpace space = spaceMapper.selectByIdForUpdate(preview.getCoupleId());
        if (space == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "情侣空间不存在");
        }

        CoupleInvitation invitation = invitationMapper.selectByCodeForUpdate(code);
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        if (invitation == null || !PENDING.equals(invitation.getStatus())
                || !invitation.getExpiresAt().isAfter(now)) {
            // 邀请码确实存在但已过期时，把状态同步为 EXPIRED 再报错。
            if (invitation != null && PENDING.equals(invitation.getStatus())
                    && !invitation.getExpiresAt().isAfter(now)) {
                invitation.setStatus(EXPIRED);
                invitationMapper.updateById(invitation);
            }
            throw new BusinessException(HttpStatus.BAD_REQUEST, "邀请码无效或已过期");
        }

        if (countMembers(space.getId()) >= 2) {
            throw new BusinessException(HttpStatus.CONFLICT, "该空间已满");
        }

        CoupleMember partner = new CoupleMember();
        partner.setCoupleId(space.getId());
        partner.setUserId(userId);
        partner.setRole(PARTNER);
        partner.setJoinedAt(now);
        memberMapper.insert(partner);

        invitation.setStatus("USED");
        invitation.setUsedById(userId);
        invitation.setUsedAt(now);
        invitationMapper.updateById(invitation);
        return toVO(space, partner);
    }

    public CoupleMember requireMember(Long userId, Long coupleId) {
        if (coupleId == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "请先创建或加入情侣空间");
        }
        CoupleMember member = memberMapper.selectOne(Wrappers.<CoupleMember>lambdaQuery()
                .eq(CoupleMember::getCoupleId, coupleId)
                .eq(CoupleMember::getUserId, userId));
        if (member == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "资源不存在或无权访问");
        }
        return member;
    }

    public Long currentCoupleId(Long userId) {
        CoupleMember member = findMembership(userId);
        return member == null ? null : member.getCoupleId();
    }

    private void requireActiveUser(Long userId) {
        User user = userMapper.selectByIdForUpdate(userId);
        if (user == null || user.getStatus() == null || user.getStatus() != 1) {
            throw new BusinessException(HttpStatus.UNAUTHORIZED, "登录状态已失效");
        }
    }

    private CoupleMember findMembership(Long userId) {
        return memberMapper.selectOne(Wrappers.<CoupleMember>lambdaQuery()
                .eq(CoupleMember::getUserId, userId)
                .orderByAsc(CoupleMember::getJoinedAt, CoupleMember::getId)
                .last("LIMIT 1"));
    }

    private long countMembers(Long coupleId) {
        return memberMapper.selectCount(Wrappers.<CoupleMember>lambdaQuery()
                .eq(CoupleMember::getCoupleId, coupleId));
    }

    private SpaceVO toVO(CoupleSpace space, CoupleMember currentMember) {
        List<CoupleMember> members = memberMapper.selectList(Wrappers.<CoupleMember>lambdaQuery()
                .eq(CoupleMember::getCoupleId, space.getId())
                .orderByAsc(CoupleMember::getJoinedAt, CoupleMember::getId));
        List<Long> userIds = members.stream().map(CoupleMember::getUserId).toList();
        Map<Long, User> users = userMapper.selectBatchIds(userIds).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));
        List<MemberVO> memberVOs = members.stream()
                .map(member -> new MemberVO(
                        member.getUserId(),
                        users.get(member.getUserId()) == null ? "未知成员" : users.get(member.getUserId()).getNickname(),
                        member.getRole(),
                        member.getJoinedAt()
                ))
                .toList();
        return new SpaceVO(
                space.getId(),
                space.getName(),
                space.getAnniversaryDate(),
                space.getDescription(),
                currentMember.getRole(),
                memberVOs.size(),
                memberVOs
        );
    }

    private InvitationVO toInvitationVO(CoupleInvitation invitation) {
        // 数据库列是 DATETIME(6)，只保留微秒且按四舍五入处理。
        // 内存对象可能带纳秒，这里对齐到同样的精度与舍入方式。
        LocalDateTime expiresAt = invitation.getExpiresAt() == null
                ? null
                : invitation.getExpiresAt().truncatedTo(ChronoUnit.MICROS)
                        .plusNanos(remainderRoundingNanos(invitation.getExpiresAt()));
        return new InvitationVO(invitation.getCode(), invitation.getStatus(), expiresAt);
    }

    /** DATETIME(6) 对超出微秒的部分按四舍五入处理，这里对齐同样的规则。 */
    private static long remainderRoundingNanos(LocalDateTime value) {
        int subMicros = value.getNano() % 1_000;
        return subMicros >= 500 ? 1_000 : 0;
    }

    private String generateCode() {
        StringBuilder code = new StringBuilder(12);
        for (int i = 0; i < 12; i++) {
            code.append(CODE_ALPHABET.charAt(RANDOM.nextInt(CODE_ALPHABET.length())));
        }
        return code.toString();
    }

    private String trimToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
