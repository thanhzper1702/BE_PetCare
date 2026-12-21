package com.petcare.o2o.module.notification;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import java.util.Locale;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/newsletter")
@Tag(name = "Newsletter", description = "Public newsletter and care journal subscription")
public class NewsletterController {

    private final NewsletterSubscriberRepository repository;

    public NewsletterController(NewsletterSubscriberRepository repository) {
        this.repository = repository;
    }

    @PostMapping("/subscribe")
    @Transactional
    @Operation(summary = "Subscribe an email address to PetCare newsletter & reminders")
    public ResponseEntity<SubscribeResponse> subscribe(@Valid @RequestBody SubscribeRequest request) {
        String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);
        if (repository.existsByEmailIgnoreCase(normalizedEmail)) {
            return ResponseEntity.ok(new SubscribeResponse(
                true,
                true,
                normalizedEmail,
                "Email này đã đăng ký nhận Tạp chí & Ưu đãi PetCare trước đó."
            ));
        }

        NewsletterSubscriber subscriber = new NewsletterSubscriber();
        subscriber.setEmail(normalizedEmail);
        subscriber.setSource(request.source() != null && !request.source().isBlank()
            ? request.source().trim().substring(0, Math.min(60, request.source().trim().length()))
            : "footer");
        repository.save(subscriber);

        return ResponseEntity.status(HttpStatus.CREATED).body(new SubscribeResponse(
            true,
            false,
            normalizedEmail,
            "Đã đăng ký nhận Tạp chí & Lịch ưu đãi từ PetCare!"
        ));
    }

    public record SubscribeRequest(
        @NotBlank(message = "Vui lòng nhập địa chỉ email.")
        @Email(message = "Địa chỉ email không hợp lệ.")
        String email,
        String source
    ) {}

    public record SubscribeResponse(
        boolean subscribed,
        boolean alreadySubscribed,
        String email,
        String message
    ) {}
}
