package com.exposync.messaging;

import com.exposync.auth.AuthService;
import com.exposync.messaging.MessagingModels.*;
import com.exposync.security.AccessTokens;
import com.exposync.security.SecurityConfiguration;
import com.exposync.user.RoleCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"dev", "test"})
@Import(MessagingControllerTests.Fixtures.class)
class MessagingControllerTests {
    private static final long ACTOR_ID = 10L;
    private static final String SESSION = "msg-sess";

    @Autowired MockMvc mvc;
    @Autowired AccessTokens tokens;
    @Autowired AuthService auth;
    @Autowired MessagingOperations messaging;

    @BeforeEach
    void resetMocks() {
        reset(auth, messaging);
    }

    @Test
    void rejectsUnauthenticatedAccessAndPlatformAdminOnAllMessagingEndpoints() throws Exception {
        mvc.perform(get("/api/v1/student/messages/conversations")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/college/messages/conversations")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/industry/messages/conversations")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/messages/conversations/1/messages")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/messages/conversations/1/messages")
                .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"Hello\"}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/messages/conversations/1/read")).andExpect(status().isUnauthorized());

        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.PLATFORM_ADMIN)));
        mvc.perform(get("/api/v1/student/messages/conversations").header("Authorization", bearer())).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/college/messages/conversations").header("Authorization", bearer())).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/industry/messages/conversations").header("Authorization", bearer())).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/messages/conversations/1").header("Authorization", bearer())).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/messages/conversations/1/messages").header("Authorization", bearer())
                .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"Admin attempt\"}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(messaging);
    }

    @ParameterizedTest
    @EnumSource(value = RoleCode.class, names = {"STUDENT"}, mode = EnumSource.Mode.EXCLUDE)
    void rejectsNonStudentsOnStudentMessagingPortal(RoleCode role) throws Exception {
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(role)));
        mvc.perform(get("/api/v1/student/messages/recipients").header("Authorization", bearer()))
                .andExpect(status().isForbidden());
        verifyNoInteractions(messaging);
    }

    @ParameterizedTest
    @EnumSource(value = RoleCode.class, names = {"COLLEGE_ADMIN", "FACULTY_COORDINATOR"}, mode = EnumSource.Mode.EXCLUDE)
    void rejectsNonCollegeOnCollegeMessagingPortal(RoleCode role) throws Exception {
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(role)));
        mvc.perform(get("/api/v1/college/messages/conversations").header("Authorization", bearer()))
                .andExpect(status().isForbidden());
        verifyNoInteractions(messaging);
    }

    @ParameterizedTest
    @EnumSource(value = RoleCode.class, names = {"INDUSTRY_ADMIN", "INDUSTRY_SUPERVISOR", "INDUSTRY_MENTOR"}, mode = EnumSource.Mode.EXCLUDE)
    void rejectsNonIndustryOnIndustryMessagingPortal(RoleCode role) throws Exception {
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(role)));
        mvc.perform(get("/api/v1/industry/messages/conversations").header("Authorization", bearer()))
                .andExpect(status().isForbidden());
        verifyNoInteractions(messaging);
    }

    @Test
    void validatesConversationCreationAndMessageLengthAndExecutesAuthorizedWorkflows() throws Exception {
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.COLLEGE_ADMIN)));

        // Blank and oversized (> 2000 chars) messages rejected with 400
        mvc.perform(post("/api/v1/messages/conversations/1/messages").header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"   \"}"))
                .andExpect(status().isBadRequest());
        String oversized = "x".repeat(2001);
        mvc.perform(post("/api/v1/messages/conversations/1/messages").header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"" + oversized + "\"}"))
                .andExpect(status().isBadRequest());

        ConversationSummary summary = new ConversationSummary(
                5L, "Schedule query", ConversationContextType.BOOKING, 12L, "EXP-BK-2026-00012",
                "CNC Practical", List.of(), "Confirming morning batch time.", "2026-12-11T15:00:00Z", 0L);
        when(messaging.createConversation(eq("college"), eq(ACTOR_ID), any())).thenReturn(summary);
        mvc.perform(post("/api/v1/college/messages/conversations").header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "recipientUserId": 22,
                                  "contextType": "BOOKING",
                                  "contextId": 12,
                                  "subject": "Schedule query",
                                  "initialMessage": "Confirming morning batch time.",
                                  "clientRequestId": "req-1"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.id").value(5));

        ConversationMessage msg = new ConversationMessage(
                11L, 5L, ACTOR_ID, "College Admin", "College Admin",
                "Updated arrival roster.", "2026-12-11T15:01:00Z", null, true);
        when(messaging.sendMessage(ACTOR_ID, 5L, "Updated arrival roster.", "req-2")).thenReturn(msg);
        mvc.perform(post("/api/v1/messages/conversations/5/messages").header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"body\":\"Updated arrival roster.\",\"clientRequestId\":\"req-2\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.ownMessage").value(true));

        when(messaging.markConversationRead(ACTOR_ID, 5L))
                .thenReturn(new MarkConversationReadResult(5L, 11L, "2026-12-11T15:02:00Z", 0L));
        mvc.perform(post("/api/v1/messages/conversations/5/read").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.unreadCount").value(0));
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

        @Bean MessagingOperations messagingOperations() {
            return mock(MessagingOperations.class);
        }

        @Bean StudentMessagingController studentMessagingController(MessagingOperations m) {
            return new StudentMessagingController(m);
        }

        @Bean CollegeMessagingController collegeMessagingController(MessagingOperations m) {
            return new CollegeMessagingController(m);
        }

        @Bean IndustryMessagingController industryMessagingController(MessagingOperations m) {
            return new IndustryMessagingController(m);
        }

        @Bean SharedMessagingController sharedMessagingController(MessagingOperations m) {
            return new SharedMessagingController(m);
        }
    }
}
