package com.ourgalaxy.capsule;

import com.baomidou.mybatisplus.annotation.TableName;
import com.ourgalaxy.common.entity.BaseEntity;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

@Getter
@Setter
@TableName("capsule")
public class Capsule extends BaseEntity {
    private Long coupleId;
    private Long creatorId;
    private Long recipientUserId;
    private Boolean jointOpening;
    private Long confirmedById;
    private Long replyToId;
    private Long memoryId;
    private String title;
    private String content;
    private LocalDateTime openAt;
    private LocalDateTime openedAt;
    private Long openedById;
    private String status;

    public boolean isRecipient(Long userId) {
        return recipientUserId == null || userId.equals(recipientUserId);
    }

    public boolean readable(Long userId, LocalDateTime now) {
        return isRecipient(userId) && "OPENED".equals(status) && !openAt.isAfter(now);
    }
}
