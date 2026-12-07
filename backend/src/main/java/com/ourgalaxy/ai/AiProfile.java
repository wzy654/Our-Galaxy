package com.ourgalaxy.ai;

import com.baomidou.mybatisplus.annotation.TableName;
import com.ourgalaxy.common.entity.BaseEntity;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@TableName("ai_profile")
public class AiProfile extends BaseEntity {

    private Long coupleId;

    private Long userId;

    private String contentMd;

    private Integer version;
}
