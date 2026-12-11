package com.exposync.review;

import com.exposync.review.ReviewModels.*;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.server.ResponseStatusException;

import java.sql.ResultSet;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class ReviewServiceTests {

    @Test
    @SuppressWarnings("unchecked")
    void enforcesMentorWriteRestrictionModeratedEditLockAndRatingBounds() throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec spec = mock(JdbcClient.StatementSpec.class);
        when(jdbc.sql(anyString())).thenReturn(spec);
        when(spec.param(any())).thenReturn(spec);
        when(spec.params(any(Object[].class))).thenReturn(spec);

        ResultSet indRs = mock(ResultSet.class);
        when(indRs.getLong("industry_id")).thenReturn(3L);
        when(indRs.getString("code")).thenReturn("INDUSTRY_MENTOR");

        when(spec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<Object> mapper = inv.getArgument(0);
            JdbcClient.MappedQuerySpec<Object> query = mock(JdbcClient.MappedQuerySpec.class);
            when(query.list()).thenAnswer(ignored -> List.of(mapper.mapRow(indRs, 0)));
            when(query.optional()).thenAnswer(ignored -> Optional.empty());
            return query;
        });

        ReviewService service = new ReviewService(jdbc);

        // Industry Mentor cannot reply to or report reviews
        assertStatus(HttpStatus.FORBIDDEN, () -> service.respondToIndustryReview(25L, 1L, "Thank you for feedback."));
        assertStatus(HttpStatus.FORBIDDEN, () -> service.reportReview(25L, 1L, "Inappropriate comment reason."));

        // Student rating range and short feedback rejected cleanly
        JdbcClient stuJdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec stuSpec = mock(JdbcClient.StatementSpec.class);
        when(stuJdbc.sql(anyString())).thenReturn(stuSpec);
        when(stuSpec.param(any())).thenReturn(stuSpec);
        JdbcClient.MappedQuerySpec<Long> stuQuery = mock(JdbcClient.MappedQuerySpec.class);
        when(stuSpec.query(Long.class)).thenReturn(stuQuery);
        when(stuQuery.optional()).thenReturn(Optional.of(1L));

        ReviewService stuService = new ReviewService(stuJdbc);
        assertStatus(HttpStatus.BAD_REQUEST, () -> stuService.submitReview(10L, 1L, null, 0, "Valid length comment."));
        assertStatus(HttpStatus.BAD_REQUEST, () -> stuService.submitReview(10L, 1L, null, 6, "Valid length comment."));
        assertStatus(HttpStatus.BAD_REQUEST, () -> stuService.submitReview(10L, 1L, null, 5, "short"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void rejectsEditingHiddenOrRemovedReviewsAndComputesNullAverageWhenUnrated() throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec spec = mock(JdbcClient.StatementSpec.class);
        when(jdbc.sql(anyString())).thenReturn(spec);
        when(spec.param(any())).thenReturn(spec);
        when(spec.params(any(), any())).thenReturn(spec);
        when(spec.params(any(Object[].class))).thenReturn(spec);

        JdbcClient.MappedQuerySpec<Long> longQuery = mock(JdbcClient.MappedQuerySpec.class);
        when(spec.query(Long.class)).thenReturn(longQuery);
        when(longQuery.optional()).thenReturn(Optional.of(1L));
        when(longQuery.single()).thenReturn(1L);

        ResultSet hiddenRs = mock(ResultSet.class);
        when(hiddenRs.getLong("id")).thenReturn(7L);
        when(hiddenRs.getString("moderation_status")).thenReturn("HIDDEN");
        when(hiddenRs.getLong("total_cnt")).thenReturn(0L);
        when(hiddenRs.getBigDecimal("avg_rating")).thenReturn(null);
        when(hiddenRs.getLong("r5")).thenReturn(0L);
        when(hiddenRs.getLong("r4")).thenReturn(0L);
        when(hiddenRs.getLong("r3")).thenReturn(0L);
        when(hiddenRs.getLong("r2")).thenReturn(0L);
        when(hiddenRs.getLong("r1")).thenReturn(0L);

        when(spec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<Object> mapper = inv.getArgument(0);
            JdbcClient.MappedQuerySpec<Object> query = mock(JdbcClient.MappedQuerySpec.class);
            when(query.optional()).thenAnswer(ignored -> Optional.ofNullable(mapper.mapRow(hiddenRs, 0)));
            when(query.single()).thenAnswer(ignored -> mapper.mapRow(hiddenRs, 0));
            return query;
        });

        ReviewService service = new ReviewService(jdbc);
        assertStatus(HttpStatus.CONFLICT, () -> service.updateReview(10L, 7L, 4, "Attempted edit after hidden."));

        ReviewRatingSummary unrated = service.getIndustryRatingSummary(10L, 3L);
        assertThat(unrated.averageRating()).isNull();
        assertThat(unrated.totalReviews()).isZero();
        assertThat(unrated.completeAggregate()).isTrue();
    }

    private static void assertStatus(HttpStatus status, org.assertj.core.api.ThrowableAssert.ThrowingCallable action) {
        assertThatThrownBy(action)
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(status);
    }
}
