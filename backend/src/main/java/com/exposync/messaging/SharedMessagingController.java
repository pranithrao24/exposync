package com.exposync.messaging;

import com.exposync.messaging.MessagingModels.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@RestController
@Validated
@RequestMapping("/api/v1/messages/conversations")
@Profile("mysql & !provision-admin")
public class SharedMessagingController {
    private final MessagingOperations messaging;

    public SharedMessagingController(MessagingOperations messaging) {
        this.messaging = messaging;
    }

    @GetMapping("/{conversationId}")
    ResponseEntity<ConversationSummary> getConversation(
            @PathVariable @Positive long conversationId,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(messaging.getConversation(actor(principal), conversationId));
    }

    @GetMapping("/{conversationId}/messages")
    ResponseEntity<MessagePage<ConversationMessage>> listMessages(
            @PathVariable @Positive long conversationId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(messaging.listConversationMessages(actor(principal), conversationId, page, size));
    }

    @PostMapping("/{conversationId}/messages")
    ResponseEntity<ConversationMessage> sendMessage(
            @PathVariable @Positive long conversationId,
            @Valid @RequestBody SendMessageRequest body,
            JwtAuthenticationToken principal) {
        ConversationMessage created = messaging.sendMessage(
                actor(principal), conversationId, body.body(), body.clientRequestId());
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(created);
    }

    @PostMapping("/{conversationId}/read")
    ResponseEntity<MarkConversationReadResult> markRead(
            @PathVariable @Positive long conversationId,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(messaging.markConversationRead(actor(principal), conversationId));
    }

    private static long actor(JwtAuthenticationToken principal) {
        return Long.parseLong(principal.getName());
    }

    public record SendMessageRequest(
            @NotBlank @Size(min = 1, max = 2000) String body,
            @Size(max = 64) String clientRequestId) {}
}
