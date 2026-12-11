package com.ourgalaxy.space;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;

@Mapper
public interface CoupleInvitationMapper extends BaseMapper<CoupleInvitation> {

    @Select("SELECT * FROM couple_invitation WHERE code = #{code} AND deleted = 0 FOR UPDATE")
    CoupleInvitation selectByCodeForUpdate(String code);

    /**
     * 不加锁地读出邀请码，用于先确定所属空间再按固定顺序加锁。
     */
    @Select("SELECT * FROM couple_invitation WHERE code = #{code} AND deleted = 0")
    CoupleInvitation selectByCode(String code);

    /**
     * 把该空间下已过期但仍标记为 PENDING 的邀请码置为 EXPIRED。
     */
    @Update("UPDATE couple_invitation SET status = 'EXPIRED' "
            + "WHERE couple_id = #{coupleId} AND status = 'PENDING' AND expires_at <= #{now} AND deleted = 0")
    int expirePendingInvitations(@Param("coupleId") Long coupleId, @Param("now") LocalDateTime now);

    /**
     * 作废该空间下所有仍然有效的邀请码。
     */
    @Update("UPDATE couple_invitation SET status = 'REVOKED' "
            + "WHERE couple_id = #{coupleId} AND status = 'PENDING' AND deleted = 0")
    int revokePendingInvitations(@Param("coupleId") Long coupleId);
}
