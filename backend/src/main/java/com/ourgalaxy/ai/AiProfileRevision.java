package com.ourgalaxy.ai;

import com.baomidou.mybatisplus.annotation.TableName;
import com.ourgalaxy.common.entity.BaseEntity;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@TableName("ai_profile_revision")
public class AiProfileRevision extends BaseEntity {

    private Long profileId;

    private Long coupleId;

    private Long userId;

    private Integer version;

    private String contentMd;

    private String source;

    private String reason;
}
