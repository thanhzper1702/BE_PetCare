package com.petcare.o2o.module.supportchat;

import com.petcare.o2o.module.media.MediaDtos.MediaAttachmentDto;
import com.petcare.o2o.module.media.MediaDtos.MediaAttachmentInput;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public final class SupportChatDtos {
    private SupportChatDtos() {}

    public record SendMessage(
        @NotNull UUID clientMessageId,
        @Size(max = 2000) String body,
        UUID attachedOrderId,
        List<MediaAttachmentInput> attachments
    ) {}

    public record MarkRead(@NotNull Long through, Long assignmentVersion) {}

    public enum Filter { ALL, WAITING, MINE, IN_PROGRESS, RESOLVED }
    public enum Action { CLAIM, RELEASE, TRANSFER, TAKEOVER, RESOLVE }

    public record Assignment(@NotNull Action action, @NotNull Long version, Long through, UUID targetId) {}
    public record Agent(UUID id, String name, String role) {}
    public record Alert(UUID conversationId, long number, String senderName, Instant sentAt, Long handoffVersion) {}

    public record AttachedOrder(
        UUID orderId,
        String orderCode,
        String status,
        String fulfillmentStatus,
        String refundStatus,
        String paymentStatus,
        String paymentMethod,
        String orderType,
        BigDecimal totalAmount,
        LocalDateTime createdAt,
        int itemCount,
        String summaryText,
        String thumbnailUrl
    ) {}

    public record Conversation(
        UUID id,
        String customerName,
        Instant updatedAt,
        long lastMessageNumber,
        String lastMessageBody,
        String lastResponderName,
        String lastResponderRole,
        String status,
        long assignmentVersion,
        String assigneeName,
        String assigneeRole,
        boolean assignedToMe,
        Instant assignedAt,
        boolean awaitingFirstReply,
        boolean unread
    ) {}

    public record CustomerThread(Conversation conversation) {}

    public record Message(
        long number,
        String senderName,
        String senderRole,
        String body,
        Instant createdAt,
        boolean mine,
        List<MediaAttachmentDto> attachments,
        AttachedOrder attachedOrder
    ) {}

    public record MessagePage(List<Message> messages, boolean hasMore) {}

    public record InboxPage(List<Conversation> conversations, boolean hasMore) {}
}
