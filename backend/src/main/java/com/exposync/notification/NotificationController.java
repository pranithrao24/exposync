package com.exposync.notification;

import com.exposync.notification.NotificationModels.*;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@RestController
@Validated
@RequestMapping("/api/v1/notifications")
@Profile("mysql & !provision-admin")
public class NotificationController {
    private final NotificationOperations notifications;

    public NotificationController(NotificationOperations notifications) {
        this.notifications = notifications;
    }

    @GetMapping("/summary")
    ResponseEntity<NotificationSummary> getSummary(JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(notifications.getSummary(actor(principal)));
    }

    @GetMapping
    ResponseEntity<NotificationPage<NotificationRecord>> listNotifications(
            @RequestParam(defaultValue = "") @Size(max = 32) String type,
            @RequestParam(defaultValue = "false") boolean unreadOnly,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "12") int size,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(notifications.listNotifications(
                        actor(principal), new NotificationFilterParams(type, unreadOnly, page, size)));
    }

    @PostMapping("/{notificationId}/read")
    ResponseEntity<NotificationRecord> markRead(
            @PathVariable @Positive long notificationId,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(notifications.markRead(actor(principal), notificationId));
    }

    @PostMapping("/read-all")
    ResponseEntity<MarkAllReadResponse> markAllRead(JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(notifications.markAllRead(actor(principal)));
    }

    private static long actor(JwtAuthenticationToken principal) {
        return Long.parseLong(principal.getName());
    }
}
