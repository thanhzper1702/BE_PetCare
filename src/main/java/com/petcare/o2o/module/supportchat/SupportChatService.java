package com.petcare.o2o.module.supportchat;

import com.petcare.o2o.common.exception.BadRequestException;
import com.petcare.o2o.common.exception.ConflictException;
import com.petcare.o2o.module.supportchat.SupportChatDtos.Agent;
import com.petcare.o2o.module.supportchat.SupportChatDtos.Alert;
import com.petcare.o2o.module.supportchat.SupportChatDtos.Assignment;
import com.petcare.o2o.module.supportchat.SupportChatDtos.Filter;
import org.springframework.scheduling.annotation.Scheduled;
import com.petcare.o2o.common.exception.ForbiddenException;
import com.petcare.o2o.common.exception.ResourceNotFoundException;
import com.petcare.o2o.module.supportchat.SupportChatDtos.Conversation;
import com.petcare.o2o.module.supportchat.SupportChatDtos.CustomerThread;
import com.petcare.o2o.module.supportchat.SupportChatDtos.InboxPage;
import com.petcare.o2o.module.supportchat.SupportChatDtos.Message;
import com.petcare.o2o.module.supportchat.SupportChatDtos.MessagePage;
import com.petcare.o2o.module.supportchat.SupportChatDtos.SendMessage;
import com.petcare.o2o.module.supportchat.SupportChatRepository.Actor;
import com.petcare.o2o.module.supportchat.SupportChatRepository.Position;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class SupportChatService {
    private static final int HISTORY_LIMIT = 30;
    private static final int INBOX_LIMIT = 25;
    private final SupportChatRepository repository;

    public SupportChatService(SupportChatRepository repository) {
        this.repository = repository;
    }

    public CustomerThread customer(UUID actorId) {
        Actor actor = authorize(actorId, true, false);
        return new CustomerThread(repository.customerSummary(actor).orElse(null));
    }

    public MessagePage customerMessages(UUID actorId, Long before, Long after) {
        authorize(actorId, true, false);
        validateCursor(before, after);
        return repository.findByCustomer(actorId)
            .map(id -> history(id, actorId, before, after))
            .orElseGet(() -> new MessagePage(List.of(), false));
    }

    @Transactional
    public Message sendCustomerMessage(UUID actorId, SendMessage request) {
        // Lock the customer row before testing for a thread so concurrent first sends share one conversation.
        Actor actor = authorize(actorId, true, true);
        UUID id = repository.findByCustomer(actorId).orElseGet(() -> repository.create(actorId));
        return append(actor, id, request);
    }

    @Transactional
    public void markCustomerRead(UUID actorId, long through) {
        authorize(actorId, true, false);
        validateRead(through);
        repository.findByCustomer(actorId).ifPresent(id -> markRead(id, actorId, through, null));
    }

    public List<Agent> agents(UUID actorId) {
        authorize(actorId, false, false);
        return repository.agents();
    }

    public List<Alert> alerts(UUID actorId, boolean customer) {
        return repository.alerts(authorize(actorId, customer, false));
    }

    @Transactional
    public Conversation assign(UUID actorId, UUID id, Assignment request) {
        Actor actor = authorize(actorId, false, true);
        Position position = repository.lockConversation(id).orElseThrow(SupportChatService::notFound);
        boolean admin = "ADMIN".equals(actor.role());
        boolean mine = actorId.equals(position.owner());
        if (position.resolved() || position.version() != request.version()) {
            throw new ConflictException("Trạng thái hội thoại đã thay đổi. Vui lòng kiểm tra lại người phụ trách.");
        }
        UUID owner = switch (request.action()) {
            case CLAIM -> {
                if (position.owner() != null) throw new ConflictException("Hội thoại đã có người phụ trách.");
                yield actorId;
            }
            case TAKEOVER -> {
                if (!admin) throw new ForbiddenException("Chỉ admin có thể tiếp quản.");
                if (position.owner() == null || mine) throw new ConflictException("Không thể tiếp quản hội thoại này.");
                yield actorId;
            }
            case TRANSFER -> {
                if (!mine && !admin) throw new ForbiddenException("Bạn không phụ trách hội thoại này.");
                UUID target = request.targetId();
                if (target == null || target.equals(position.owner()) || target.equals(actorId)
                    || repository.findActor(target, false).filter(a -> a.active() && a.support()).isEmpty()) {
                    throw new BadRequestException("Hãy chọn một nhân viên khác đang hoạt động.");
                }
                yield target;
            }
            case RELEASE, RESOLVE -> {
                if (!mine && !admin) throw new ForbiddenException("Bạn không phụ trách hội thoại này.");
                if (position.owner() == null) throw new ConflictException("Hội thoại đang chờ tiếp nhận.");
                if (request.action() == SupportChatDtos.Action.RESOLVE
                    && (request.through() == null || request.through() != position.last())) {
                    throw new ConflictException("Có tin nhắn mới. Hãy đọc trước khi hoàn thành.");
                }
                yield null;
            }
        };
        repository.changeOwner(id, actorId, owner, request.action().name(), position);
        return repository.summary(actor, id).orElseThrow(SupportChatService::notFound);
    }

    @Scheduled(fixedDelay = 30000, initialDelay = 30000)
    @Transactional
    public void releaseExpiredAssignments() {
        for (UUID id : repository.expiredAssignments()) {
            repository.lockConversation(id).ifPresent(position ->
                repository.changeOwner(id, null, null, "EXPIRE", position));
        }
    }

    public InboxPage inbox(UUID actorId, int page, Filter filter) {
        Actor actor = authorize(actorId, false, false);
        if (page < 0) throw new BadRequestException("Số trang không hợp lệ.");
        List<Conversation> conversations = repository.inbox(actor, (long) page * INBOX_LIMIT, INBOX_LIMIT + 1, filter);
        boolean hasMore = conversations.size() > INBOX_LIMIT;
        return new InboxPage(hasMore ? conversations.subList(0, INBOX_LIMIT) : conversations, hasMore);
    }

    public Conversation supportConversation(UUID actorId, UUID id) {
        Actor actor = authorize(actorId, false, false);
        return repository.summary(actor, id).orElseThrow(SupportChatService::notFound);
    }

    public MessagePage supportMessages(UUID actorId, UUID id, Long before, Long after) {
        authorize(actorId, false, false);
        validateCursor(before, after);
        if (!repository.exists(id)) throw notFound();
        return history(id, actorId, before, after);
    }

    @Transactional
    public Message sendSupportMessage(UUID actorId, UUID id, SendMessage request) {
        return append(authorize(actorId, false, true), id, request);
    }

    @Transactional
    public void markSupportRead(UUID actorId, UUID id, long through, Long assignmentVersion) {
        authorize(actorId, false, false);
        validateRead(through);
        markRead(id, actorId, through, assignmentVersion);
    }

    private Actor authorize(UUID actorId, boolean customer, boolean lock) {
        Actor actor = repository.findActor(actorId, lock)
            .orElseThrow(() -> new ForbiddenException("Tài khoản không có quyền sử dụng hỗ trợ."));
        boolean allowed = customer ? actor.customer() : actor.support();
        if (!actor.active() || !allowed) {
            throw new ForbiddenException("Tài khoản không có quyền sử dụng hỗ trợ.");
        }
        return actor;
    }

    private Message append(Actor actor, UUID id, SendMessage request) {
        String body = request.body().strip();
        if (body.isBlank() || body.indexOf(0) >= 0) {
            throw new BadRequestException("Nội dung tin nhắn không hợp lệ.");
        }
        Position position = repository.lockConversation(id).orElseThrow(SupportChatService::notFound);
        // The conversation lock orders writes and makes duplicate retries safe, including a lost HTTP response.
        return repository.findMessageByRequest(id, actor.id(), request.clientMessageId())
            .orElseGet(() -> {
                if (actor.support() && !actor.id().equals(position.owner())) {
                    throw new ConflictException("Chỉ người đang phụ trách mới có thể gửi tin. Bản nháp vẫn được giữ.");
                }
                if (actor.customer() && position.resolved()) {
                    repository.changeOwner(id, actor.id(), null, "REOPEN", position);
                }
                return repository.insertMessage(id, position.last() + 1, actor, request.clientMessageId(), body);
            });
    }

    private MessagePage history(UUID id, UUID viewer, Long before, Long after) {
        List<Message> rows = repository.messages(id, viewer, before, after, HISTORY_LIMIT + 1);
        boolean hasMore = rows.size() > HISTORY_LIMIT;
        List<Message> messages = new ArrayList<>(hasMore ? rows.subList(0, HISTORY_LIMIT) : rows);
        if (after == null) Collections.reverse(messages);
        return new MessagePage(messages, hasMore);
    }

    private void markRead(UUID id, UUID actor, long through, Long assignmentVersion) {
        Position position = repository.lockConversation(id).orElseThrow(SupportChatService::notFound);
        long read = Math.min(through, position.last());
        if (read > 0) repository.markRead(id, actor, read);
        if (actor.equals(position.owner()) && assignmentVersion != null && assignmentVersion == position.version()
            && read == position.last()) {
            repository.acknowledgeHandoff(id);
        }
    }

    private static void validateCursor(Long before, Long after) {
        if (before != null && (before <= 0 || after != null) || after != null && after < 0) {
            throw new BadRequestException("Mốc tải tin nhắn không hợp lệ.");
        }
    }

    private static void validateRead(long through) {
        if (through < 0) throw new BadRequestException("Mốc đã đọc không hợp lệ.");
    }

    private static ResourceNotFoundException notFound() {
        return new ResourceNotFoundException("Không tìm thấy hội thoại.");
    }
}
