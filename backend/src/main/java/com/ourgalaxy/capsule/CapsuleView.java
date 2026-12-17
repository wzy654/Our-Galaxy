package com.ourgalaxy.capsule;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

public record CapsuleView(
        Long id, Long creatorId, Long recipientUserId, String title, Instant createdAt,
        Instant openAt, Instant openedAt, Long openedById, boolean recipient
) {
    static CapsuleView of(Capsule item, Long userId) {
        return new CapsuleView(item.getId(), item.getCreatorId(), item.getRecipientUserId(),
                item.getTitle(), item.getCreateTime().toInstant(ZoneOffset.UTC),
                item.getOpenAt().toInstant(ZoneOffset.UTC),
                item.getOpenedAt() == null ? null : item.getOpenedAt().toInstant(ZoneOffset.UTC),
                item.getOpenedById(), item.isRecipient(userId));
    }

    public record Mailbox(Instant serverTime, List<CapsuleView> items) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Detail(CapsuleView capsule, String content, List<Long> photoIds) {}
}
