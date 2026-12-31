package com.petcare.o2o.module.supportchat;

import com.petcare.o2o.common.security.UserPrincipal;
import com.petcare.o2o.module.supportchat.SupportChatDtos.Agent;
import com.petcare.o2o.module.supportchat.SupportChatDtos.Alert;
import com.petcare.o2o.module.supportchat.SupportChatDtos.Assignment;
import com.petcare.o2o.module.supportchat.SupportChatDtos.AttachedOrder;
import com.petcare.o2o.module.supportchat.SupportChatDtos.Conversation;
import com.petcare.o2o.module.supportchat.SupportChatDtos.CustomerThread;
import com.petcare.o2o.module.supportchat.SupportChatDtos.InboxPage;
import com.petcare.o2o.module.supportchat.SupportChatDtos.MarkRead;
import com.petcare.o2o.module.supportchat.SupportChatDtos.Message;
import com.petcare.o2o.module.supportchat.SupportChatDtos.MessagePage;
import com.petcare.o2o.module.supportchat.SupportChatDtos.SendMessage;
import com.petcare.o2o.module.supportchat.SupportChatDtos.Filter;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/support-chat")
public class SupportChatController {
    private final SupportChatService chat;

    public SupportChatController(SupportChatService chat) {
        this.chat = chat;
    }

    @GetMapping("/customer")
    @PreAuthorize("hasRole('CUSTOMER')")
    public ResponseEntity<CustomerThread> customer(@AuthenticationPrincipal UserPrincipal actor) {
        return privateResponse(chat.customer(actor.getId()));
    }

    @GetMapping("/customer/recent-orders")
    @PreAuthorize("hasRole('CUSTOMER')")
    public ResponseEntity<List<AttachedOrder>> recentCustomerOrders(@AuthenticationPrincipal UserPrincipal actor) {
        return privateResponse(chat.recentCustomerOrders(actor.getId()));
    }

    @GetMapping("/customer/messages")
    @PreAuthorize("hasRole('CUSTOMER')")
    public ResponseEntity<MessagePage> customerMessages(
        @AuthenticationPrincipal UserPrincipal actor,
        @RequestParam(required = false) Long before,
        @RequestParam(required = false) Long after
    ) {
        return privateResponse(chat.customerMessages(actor.getId(), before, after));
    }

    @PostMapping("/customer/messages")
    @PreAuthorize("hasRole('CUSTOMER')")
    public ResponseEntity<Message> sendCustomerMessage(
        @AuthenticationPrincipal UserPrincipal actor, @Valid @RequestBody SendMessage request
    ) {
        return privateResponse(chat.sendCustomerMessage(actor.getId(), request));
    }

    @PutMapping("/customer/read")
    @PreAuthorize("hasRole('CUSTOMER')")
    public ResponseEntity<Void> markCustomerRead(
        @AuthenticationPrincipal UserPrincipal actor, @Valid @RequestBody MarkRead request
    ) {
        chat.markCustomerRead(actor.getId(), request.through());
        return noContent();
    }

    @GetMapping("/alerts")
    @PreAuthorize("hasAnyRole('STAFF', 'ADMIN', 'CUSTOMER')")
    public ResponseEntity<List<Alert>> alerts(@AuthenticationPrincipal UserPrincipal actor) {
        return privateResponse(chat.alerts(actor.getId(), "CUSTOMER".equals(actor.getRole())));
    }

    @GetMapping("/agents")
    @PreAuthorize("hasAnyRole('STAFF', 'ADMIN')")
    public ResponseEntity<List<Agent>> agents(@AuthenticationPrincipal UserPrincipal actor) {
        return privateResponse(chat.agents(actor.getId()));
    }

    @PostMapping("/inbox/{id}/assignment")
    @PreAuthorize("hasAnyRole('STAFF', 'ADMIN')")
    public ResponseEntity<Conversation> assignment(
        @AuthenticationPrincipal UserPrincipal actor, @PathVariable UUID id, @Valid @RequestBody Assignment request
    ) {
        return privateResponse(chat.assign(actor.getId(), id, request));
    }

    @GetMapping("/inbox")
    @PreAuthorize("hasAnyRole('STAFF', 'ADMIN')")
    public ResponseEntity<InboxPage> inbox(
        @AuthenticationPrincipal UserPrincipal actor, @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "ALL") Filter filter
    ) {
        return privateResponse(chat.inbox(actor.getId(), page, filter));
    }

    @GetMapping("/inbox/{id}")
    @PreAuthorize("hasAnyRole('STAFF', 'ADMIN')")
    public ResponseEntity<Conversation> conversation(
        @AuthenticationPrincipal UserPrincipal actor, @PathVariable UUID id
    ) {
        return privateResponse(chat.supportConversation(actor.getId(), id));
    }

    @GetMapping("/inbox/{id}/messages")
    @PreAuthorize("hasAnyRole('STAFF', 'ADMIN')")
    public ResponseEntity<MessagePage> supportMessages(
        @AuthenticationPrincipal UserPrincipal actor, @PathVariable UUID id,
        @RequestParam(required = false) Long before,
        @RequestParam(required = false) Long after
    ) {
        return privateResponse(chat.supportMessages(actor.getId(), id, before, after));
    }

    @PostMapping("/inbox/{id}/messages")
    @PreAuthorize("hasAnyRole('STAFF', 'ADMIN')")
    public ResponseEntity<Message> sendSupportMessage(
        @AuthenticationPrincipal UserPrincipal actor, @PathVariable UUID id,
        @Valid @RequestBody SendMessage request
    ) {
        return privateResponse(chat.sendSupportMessage(actor.getId(), id, request));
    }

    @PutMapping("/inbox/{id}/read")
    @PreAuthorize("hasAnyRole('STAFF', 'ADMIN')")
    public ResponseEntity<Void> markSupportRead(
        @AuthenticationPrincipal UserPrincipal actor, @PathVariable UUID id, @Valid @RequestBody MarkRead request
    ) {
        chat.markSupportRead(actor.getId(), id, request.through(), request.assignmentVersion());
        return noContent();
    }

    private static <T> ResponseEntity<T> privateResponse(T data) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(data);
    }

    private static ResponseEntity<Void> noContent() {
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }
}
