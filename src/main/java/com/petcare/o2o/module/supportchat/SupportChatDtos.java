package com.petcare.o2o.module.supportchat;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class SupportChatDtos {
    private SupportChatDtos() {}

    public record SendMessage(
        @NotNull UUID clientMessageId,
        @NotBlank @Size(max = 2000) String body
    ) {}

    public record MarkRead(@NotNull Long through, Long assignmentVersion) {}

    public enum Filter { ALL, WAITING, MINE, IN_PROGRESS, RESOLVED }
    public enum Action { CLAIM, RELEASE, TRANSFER, TAKEOVER, RESOLVE }

    public record Assignment(@NotNull Action action, @NotNull Long version, Long through, UUID targetId) {}
    public record Agent(UUID id, String name, String role) {}
    public record Alert(UUID conversationId, long number, String senderName, Instant sentAt, Long handoffVersion) {}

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
        boolean mine
    ) {}

    public record MessagePage(List<Message> messages, boolean hasMore) {}

    public record InboxPage(List<Conversation> conversations, boolean hasMore) {}
}
