package com.ourgalaxy.ai;

import com.baomidou.mybatisplus.annotation.TableName;
import com.ourgalaxy.common.entity.BaseEntity;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@TableName("ai_message")
public class AiMessage extends BaseEntity {

    private Long conversationId;

    private Long coupleId;

    private Long userId;

    private String role;

    private String content;

    private Integer profileVersion;
}
