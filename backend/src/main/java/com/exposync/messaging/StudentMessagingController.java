package com.exposync.messaging;

import com.exposync.messaging.MessagingModels.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@Validated
@RequestMapping("/api/v1/student/messages")
@Profile("mysql & !provision-admin")
public class StudentMessagingController {
    private final MessagingOperations messaging;

    public StudentMessagingController(MessagingOperations messaging) {
        this.messaging = messaging;
    }

    @GetMapping("/conversations")
    ResponseEntity<MessagePage<ConversationSummary>> listConversations(
            @RequestParam(defaultValue = "") @Size(max = 160) String search,
            @RequestParam(defaultValue = "") @Size(max = 32) String contextType,
            @RequestParam(defaultValue = "false") boolean unreadOnly,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(messaging.listConversations("student", actor(principal),
                        new ConversationFilterParams(search, contextType, unreadOnly, page, size)));
    }

    @GetMapping("/recipients")
    ResponseEntity<List<AuthorizedRecipientOption>> listRecipients(
            @RequestParam(defaultValue = "") @Size(max = 32) String contextType,
            @RequestParam(required = false) @Positive Long contextId,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(messaging.listAuthorizedRecipients("student", actor(principal), contextType, contextId));
    }

    @PostMapping("/conversations")
    ResponseEntity<ConversationSummary> createConversation(
            @Valid @RequestBody CreateConversationRequest body,
            JwtAuthenticationToken principal) {
        ConversationSummary created = messaging.createConversation("student", actor(principal),
                new CreateConversationCommand(body.recipientUserId(), body.contextType(), body.contextId(),
                        body.subject(), body.initialMessage(), body.clientRequestId()));
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(created);
    }

    @GetMapping("/unread-count")
    ResponseEntity<MessagingUnreadSummary> unreadSummary(JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(messaging.getUnreadSummary("student", actor(principal)));
    }

    private static long actor(JwtAuthenticationToken principal) {
        return Long.parseLong(principal.getName());
    }

    public record CreateConversationRequest(
            @NotNull @Positive Long recipientUserId,
            @NotNull ConversationContextType contextType,
            @NotNull @Positive Long contextId,
            @NotBlank @Size(min = 3, max = 160) String subject,
            @NotBlank @Size(min = 1, max = 2000) String initialMessage,
            @Size(max = 64) String clientRequestId) {}
}
