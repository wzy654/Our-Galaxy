package com.ourgalaxy.memory;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ourgalaxy.memory.dto.MemoryStar;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface MemoryEventMapper extends BaseMapper<MemoryEvent> {

    @Select("""
            SELECT e.id, e.title, e.event_date, e.location_name, e.star_type,
                   e.latitude, e.longitude, e.position_x, e.position_y, e.position_z,
                   (SELECT m.file_id FROM memory_media m
                    WHERE m.couple_id=e.couple_id AND m.memory_id=e.id AND m.deleted=0
                    ORDER BY m.sort_order, m.id LIMIT 1) AS cover_file_id,
                   (SELECT COUNT(*) FROM memory_media m
                    WHERE m.couple_id=e.couple_id AND m.memory_id=e.id AND m.deleted=0) AS media_count
            FROM memory_event e
            WHERE e.couple_id=#{coupleId} AND e.deleted=0
            ORDER BY e.event_date DESC, e.id DESC
            """)
    List<MemoryStar> stars(@Param("coupleId") Long coupleId);

    @Select("""
            SELECT e.id FROM memory_event e
            WHERE e.couple_id=#{coupleId} AND e.deleted=0 AND (
                LOCATE(#{keyword}, e.title) > 0 OR LOCATE(#{keyword}, e.content) > 0
                OR LOCATE(#{keyword}, e.location_name) > 0
                OR LOCATE(#{keyword}, CAST(e.event_date AS CHAR)) > 0
                OR EXISTS (SELECT 1 FROM memory_tag t
                    WHERE t.couple_id=e.couple_id AND t.memory_id=e.id AND t.deleted=0
                    AND LOCATE(#{keyword}, t.name) > 0)
            )
            """)
    List<Long> search(@Param("coupleId") Long coupleId, @Param("keyword") String keyword);
}
