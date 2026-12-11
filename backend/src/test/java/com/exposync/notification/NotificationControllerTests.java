package com.exposync.notification;

import com.exposync.auth.AuthService;
import com.exposync.notification.NotificationModels.*;
import com.exposync.security.AccessTokens;
import com.exposync.security.SecurityConfiguration;
import com.exposync.user.RoleCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"dev", "test"})
@Import(NotificationControllerTests.Fixtures.class)
class NotificationControllerTests {
    private static final long ACTOR_ID = 10L;
    private static final String SESSION = "notif-sess";

    @Autowired MockMvc mvc;
    @Autowired AccessTokens tokens;
    @Autowired AuthService auth;
    @Autowired NotificationOperations notifications;

    @BeforeEach
    void resetMocks() {
        reset(auth, notifications);
    }

    @Test
    void enforcesAuthenticationAndReturnsNoStoreNotificationResponses() throws Exception {
        mvc.perform(get("/api/v1/notifications/summary")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/notifications")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/notifications/1/read")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/notifications/read-all")).andExpect(status().isUnauthorized());

        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.STUDENT)));
        NotificationRecord item = new NotificationRecord(
                1L, NotificationType.BOOKING_CONFIRMATION, "Booking confirmed",
                "CNC Practical booking confirmed.", "2026-12-11T15:00:00Z", null, false,
                "/student/bookings", "View Bookings");
        when(notifications.getSummary(ACTOR_ID)).thenReturn(new NotificationSummary(1L, List.of(item)));
        when(notifications.listNotifications(eq(ACTOR_ID), any()))
                .thenReturn(new NotificationPage<>(List.of(item), 0, 12, 1L, 1));
        when(notifications.markRead(ACTOR_ID, 1L))
                .thenReturn(new NotificationRecord(
                        1L, NotificationType.BOOKING_CONFIRMATION, "Booking confirmed",
                        "CNC Practical booking confirmed.", "2026-12-11T15:00:00Z",
                        "2026-12-11T15:01:00Z", true, "/student/bookings", "View Bookings"));
        when(notifications.markAllRead(ACTOR_ID)).thenReturn(new MarkAllReadResponse(1));

        mvc.perform(get("/api/v1/notifications/summary").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.unreadCount").value(1));
        mvc.perform(get("/api/v1/notifications?unreadOnly=true").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].type").value("BOOKING_CONFIRMATION"));
        mvc.perform(post("/api/v1/notifications/1/read").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.read").value(true));
        mvc.perform(post("/api/v1/notifications/read-all").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.markedCount").value(1));
    }

    private String bearer() {
        return "Bearer " + tokens.issue(ACTOR_ID, SESSION, Instant.now());
    }

    private AuthService.Account account(RoleCode role) {
        return new AuthService.Account(ACTOR_ID, 1L, List.of(role), false, true);
    }

    @TestConfiguration
    static class Fixtures {
        @Bean AccessTokens testTokens() {
            byte[] key = new byte[32];
            new SecureRandom().nextBytes(key);
            return new AccessTokens(Base64.getEncoder().encodeToString(key));
        }

        @Bean AuthService authService() {
            return mock(AuthService.class);
        }

        @Bean NotificationOperations notificationOperations() {
            return mock(NotificationOperations.class);
        }

        @Bean NotificationController notificationController(NotificationOperations n) {
            return new NotificationController(n);
        }
    }
}
