package com.exposync.review;

import com.exposync.auth.AuthService;
import com.exposync.opportunity.OpportunityModels.ExposureType;
import com.exposync.review.ReviewModels.*;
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

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"dev", "test"})
@Import(ReviewControllerTests.Fixtures.class)
class ReviewControllerTests {
    private static final long ACTOR_ID = 10L;
    private static final String SESSION = "rev-sess";

    @Autowired MockMvc mvc;
    @Autowired AccessTokens tokens;
    @Autowired AuthService auth;
    @Autowired ReviewOperations reviews;

    @BeforeEach
    void resetMocks() {
        reset(auth, reviews);
    }

    @Test
    void enforcesAuthenticationAndDiscoveryBoundsAcrossAllReviewEndpoints() throws Exception {
        mvc.perform(get("/api/v1/student/reviews")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/college/reviews")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/industry/reviews")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/admin/reviews")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/opportunities/1/reviews")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/industries/1/rating-summary")).andExpect(status().isUnauthorized());

        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.INDUSTRY_ADMIN)));
        mvc.perform(get("/api/v1/opportunities/1/reviews").header("Authorization", bearer())).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/reviews").header("Authorization", bearer())).andExpect(status().isForbidden());
        verifyNoInteractions(reviews);
    }

    @ParameterizedTest
    @EnumSource(value = RoleCode.class, names = {"PLATFORM_ADMIN"}, mode = EnumSource.Mode.EXCLUDE)
    void rejectsNonPlatformAdminsFromAdminReviewModeration(RoleCode role) throws Exception {
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(role)));
        mvc.perform(post("/api/v1/admin/reviews/1/moderate").header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"HIDE\",\"reason\":\"Off-topic spam content.\"}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(reviews);
    }

    @Test
    void validatesReviewRatingAndFeedbackLengthAndSupportsAuthorizedStudentIndustryAndAdminActions() throws Exception {
        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.STUDENT)));

        // Out-of-range rating and short comment -> 400
        mvc.perform(post("/api/v1/student/reviews").header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingId\":5,\"rating\":6,\"comment\":\"Great industrial exposure workshop!\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/student/reviews").header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingId\":5,\"rating\":5,\"comment\":\"Too short\"}"))
                .andExpect(status().isBadRequest());

        ReviewRecord rec = new ReviewRecord(
                3L, 5L, 20L, 4L, "CNC Workshop", ExposureType.PRACTICAL_TRAINING,
                2L, "Edunet Private Limited", 1L, "VNR College", "Mechanical",
                "Aarav Student", 5, "Well-supervised machining safety walkthrough.",
                "2026-12-11T15:00:00Z", null, null, null,
                ReviewModerationStatus.PUBLISHED, null, 0, true);
        when(reviews.submitReview(ACTOR_ID, 5L, null, 5, "Well-supervised machining safety walkthrough.")).thenReturn(rec);
        mvc.perform(post("/api/v1/student/reviews").header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingId\":5,\"rating\":5,\"comment\":\"Well-supervised machining safety walkthrough.\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.moderationStatus").value("PUBLISHED"));

        when(reviews.getIndustryRatingSummary(ACTOR_ID, 2L))
                .thenReturn(new ReviewRatingSummary(new BigDecimal("4.50"), 2L, true, Map.of(5, 1L, 4, 1L, 3, 0L, 2, 0L, 1, 0L)));
        mvc.perform(get("/api/v1/industries/2/rating-summary").header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.averageRating").value(4.5));

        when(auth.accessAccount("10", SESSION)).thenReturn(Optional.of(account(RoleCode.PLATFORM_ADMIN)));
        mvc.perform(post("/api/v1/admin/reviews/3/moderate").header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"HIDE\",\"reason\":\"bad\"}"))
                .andExpect(status().isBadRequest());
        when(reviews.moderateReview(ACTOR_ID, 3L, ReviewModerationDecision.HIDE, "Contains abusive content."))
                .thenReturn(rec);
        mvc.perform(post("/api/v1/admin/reviews/3/moderate").header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"HIDE\",\"reason\":\"Contains abusive content.\"}"))
                .andExpect(status().isOk());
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

        @Bean ReviewOperations reviewOperations() {
            return mock(ReviewOperations.class);
        }

        @Bean StudentReviewController studentReviewController(ReviewOperations r) {
            return new StudentReviewController(r);
        }

        @Bean CollegeReviewController collegeReviewController(ReviewOperations r) {
            return new CollegeReviewController(r);
        }

        @Bean IndustryReviewController industryReviewController(ReviewOperations r) {
            return new IndustryReviewController(r);
        }

        @Bean AdminReviewController adminReviewController(ReviewOperations r) {
            return new AdminReviewController(r);
        }

        @Bean ReviewDiscoveryController reviewDiscoveryController(ReviewOperations r) {
            return new ReviewDiscoveryController(r);
        }
    }
}
