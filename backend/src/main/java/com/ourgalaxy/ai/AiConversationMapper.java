package com.ourgalaxy.ai;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface AiConversationMapper extends BaseMapper<AiConversation> {

    @Insert("""
            INSERT INTO ai_conversation (couple_id, user_id, title, create_time, update_time, deleted)
            VALUES (#{coupleId}, #{userId}, #{title}, #{createTime}, #{updateTime}, 0)
            ON DUPLICATE KEY UPDATE id = LAST_INSERT_ID(id)
            """)
    int insertIfAbsent(AiConversation conversation);
}
