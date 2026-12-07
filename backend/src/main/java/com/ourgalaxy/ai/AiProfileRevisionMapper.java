package com.ourgalaxy.ai;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface AiProfileRevisionMapper extends BaseMapper<AiProfileRevision> {

    @Insert("""
            INSERT INTO ai_profile_revision
                (profile_id, couple_id, user_id, version, content_md, source, reason, create_time, update_time, deleted)
            VALUES
                (#{profileId}, #{coupleId}, #{userId}, #{version}, #{contentMd}, #{source}, #{reason}, #{createTime}, #{updateTime}, 0)
            ON DUPLICATE KEY UPDATE id = LAST_INSERT_ID(id)
            """)
    int insertIfAbsent(AiProfileRevision revision);
}
