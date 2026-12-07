package com.ourgalaxy.ai;

import com.baomidou.mybatisplus.annotation.TableName;
import com.ourgalaxy.common.entity.BaseEntity;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@TableName("ai_record")
public class AiRecord extends BaseEntity {

    private Long coupleId;

    private Long userId;

    private String feature;

    private String prompt;

    private String response;

    private String provider;

    private String model;

    private String status;

    private String errorMessage;

    private Integer tokenUsage;

    private Long latencyMs;
}
