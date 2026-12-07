package com.ourgalaxy.ai;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface AiProfileMapper extends BaseMapper<AiProfile> {

    @Insert("""
            INSERT INTO ai_profile (couple_id, user_id, content_md, version, create_time, update_time, deleted)
            VALUES (#{coupleId}, #{userId}, #{contentMd}, 1, #{createTime}, #{updateTime}, 0)
            ON DUPLICATE KEY UPDATE id = LAST_INSERT_ID(id)
            """)
    int insertIfAbsent(AiProfile profile);
}
