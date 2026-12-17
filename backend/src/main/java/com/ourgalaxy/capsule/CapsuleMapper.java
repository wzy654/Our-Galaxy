package com.ourgalaxy.capsule;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface CapsuleMapper extends BaseMapper<Capsule> {

    default List<Capsule> mailbox(Long coupleId, Long userId) {
        return selectList(Wrappers.<Capsule>lambdaQuery()
                .select(Capsule::getId, Capsule::getTitle, Capsule::getCreatorId, Capsule::getRecipientUserId,
                        Capsule::getCreateTime, Capsule::getOpenAt, Capsule::getOpenedAt,
                        Capsule::getOpenedById, Capsule::getStatus, Capsule::getJointOpening,
                        Capsule::getConfirmedById, Capsule::getReplyToId)
                .eq(Capsule::getCoupleId, coupleId)
                .and(q -> q.isNull(Capsule::getRecipientUserId)
                        .or().eq(Capsule::getRecipientUserId, userId)
                        .or().eq(Capsule::getCreatorId, userId))
                .orderByAsc(Capsule::getOpenAt, Capsule::getId));
    }

    @Select("""
            SELECT * FROM capsule WHERE id=#{id} AND couple_id=#{coupleId} AND deleted=0
            AND (recipient_user_id IS NULL OR recipient_user_id=#{userId}) FOR UPDATE
            """)
    Capsule lockForRecipient(Long id, Long coupleId, Long userId);

    @Select("SELECT id FROM memory_event WHERE id=#{memoryId} AND couple_id=#{coupleId} AND deleted=0")
    Long activeMemory(Long memoryId, Long coupleId);

    default Capsule forPhoto(Long id, Long coupleId) {
        return selectOne(Wrappers.<Capsule>lambdaQuery()
                .select(Capsule::getRecipientUserId, Capsule::getOpenAt, Capsule::getStatus)
                .eq(Capsule::getId, id).eq(Capsule::getCoupleId, coupleId));
    }
}
