package com.exposync.opportunity;

import com.exposync.opportunity.OpportunityModels.*;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class OpportunityServiceTests {
    @Test
    @SuppressWarnings("unchecked")
    void industrySupervisorCannotCreateOrMutateOpportunitiesOrSessions() throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec spec = mock(JdbcClient.StatementSpec.class);
        when(jdbc.sql(anyString())).thenReturn(spec);
        when(spec.param(20L)).thenReturn(spec);

        ResultSet rs = mock(ResultSet.class);
        when(rs.getLong("industry_id")).thenReturn(2L);
        when(rs.getBoolean("industry_admin")).thenReturn(false);

        when(spec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<Object> mapper = inv.getArgument(0);
            Object mapped = mapper.mapRow(rs, 0);
            JdbcClient.MappedQuerySpec<Object> query = mock(JdbcClient.MappedQuerySpec.class);
            when(query.optional()).thenReturn(Optional.ofNullable(mapped));
            return query;
        });

        var service = new OpportunityService(jdbc);
        var oppSave = validOpportunity(OpportunityStatus.DRAFT);
        var sessionSave = validSession(SessionState.SCHEDULED);

        assertForbidden(() -> service.createOpportunity(20L, oppSave));
        assertForbidden(() -> service.updateOpportunity(20L, 5L, oppSave));
        assertForbidden(() -> service.updateOpportunityStatus(20L, 5L, OpportunityStatus.PUBLISHED));
        assertForbidden(() -> service.createSession(20L, 5L, sessionSave));
        assertForbidden(() -> service.updateSession(20L, 5L, 9L, sessionSave));
        assertForbidden(() -> service.updateSessionStatus(20L, 5L, 9L, SessionState.OPEN));
    }

    @Test
    @SuppressWarnings("unchecked")
    void validatesOpportunityAndSessionRulesBeforeWriting() throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec spec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.MappedQuerySpec<Long> idQuery = mock(JdbcClient.MappedQuerySpec.class);
        JdbcClient.MappedQuerySpec<String> statusQuery = mock(JdbcClient.MappedQuerySpec.class);

        when(jdbc.sql(anyString())).thenReturn(spec);
        when(spec.param(any())).thenReturn(spec);
        when(spec.params(any(), any())).thenReturn(spec);

        ResultSet scopeRs = mock(ResultSet.class);
        when(scopeRs.getLong("industry_id")).thenReturn(2L);
        when(scopeRs.getBoolean("industry_admin")).thenReturn(true);

        when(spec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<Object> mapper = inv.getArgument(0);
            Object mapped = mapper.mapRow(scopeRs, 0);
            JdbcClient.MappedQuerySpec<Object> scopeQuery = mock(JdbcClient.MappedQuerySpec.class);
            when(scopeQuery.optional()).thenReturn(Optional.ofNullable(mapped));
            return scopeQuery;
        });
        when(spec.query(Long.class)).thenReturn(idQuery);
        when(idQuery.optional()).thenReturn(Optional.of(2L));
        when(spec.query(String.class)).thenReturn(statusQuery);
        when(statusQuery.optional()).thenReturn(Optional.of("PUBLISHED"));

        var service = new OpportunityService(jdbc);

        // Missing location for ON_SITE
        assertBadRequest(() -> service.createOpportunity(10L, new OpportunitySave(
                "Plant Visit", ExposureType.INDUSTRIAL_VISIT, "Guided plant tour for students.",
                DeliveryMode.ON_SITE, "   ", PricingType.FREE, BigDecimal.ZERO, "INR",
                null, null, OpportunityStatus.DRAFT)));

        // Paid opportunity with zero price
        assertBadRequest(() -> service.createOpportunity(10L, new OpportunitySave(
                "Plant Visit", ExposureType.INDUSTRIAL_VISIT, "Guided plant tour for students.",
                DeliveryMode.REMOTE, null, PricingType.PAID, BigDecimal.ZERO, "INR",
                null, null, OpportunityStatus.DRAFT)));

        // New opportunity starting as ARCHIVED
        assertBadRequest(() -> service.createOpportunity(10L, validOpportunity(OpportunityStatus.ARCHIVED)));

        // Session with endAt before startAt
        assertBadRequest(() -> service.createSession(10L, 5L, new SessionSave(
                "Batch 1", "2026-12-20T12:00:00Z", "2026-12-20T09:00:00Z", 20,
                PricingType.FREE, BigDecimal.ZERO, "INR", SessionState.SCHEDULED)));

        // Session with invalid capacity
        assertBadRequest(() -> service.createSession(10L, 5L, new SessionSave(
                "Batch 1", "2026-12-20T09:00:00Z", "2026-12-20T12:00:00Z", 0,
                PricingType.FREE, BigDecimal.ZERO, "INR", SessionState.SCHEDULED)));

        // Discovery date range reversed
        assertBadRequest(() -> service.listPublishedForStudent(10L, new DiscoveryFilters(
                "", "", "", "", "", "2026-12-25", "2026-12-20", "", 0, 12)));
    }

    @Test
    @SuppressWarnings("unchecked")
    void enforcesCrossIndustryNotFoundAndCapacityConflicts() throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec scopeSpec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.StatementSpec lockIndustrySpec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.StatementSpec oppSpec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.StatementSpec sessionSpec = mock(JdbcClient.StatementSpec.class);

        JdbcClient.MappedQuerySpec<Long> idQuery = mock(JdbcClient.MappedQuerySpec.class);
        JdbcClient.MappedQuerySpec<String> statusQuery = mock(JdbcClient.MappedQuerySpec.class);
        JdbcClient.MappedQuerySpec<Object> oppMissingQuery = mock(JdbcClient.MappedQuerySpec.class);

        when(jdbc.sql(anyString())).thenAnswer(inv -> {
            String sql = inv.getArgument(0);
            if (sql.contains("MAX(r.code = 'INDUSTRY_ADMIN')")) return scopeSpec;
            if (sql.startsWith("SELECT id FROM organizations")) return lockIndustrySpec;
            if (sql.contains("SELECT capacity, booked_count FROM exposure_sessions")) return sessionSpec;
            return oppSpec;
        });

        ResultSet scopeRs = mock(ResultSet.class);
        when(scopeRs.getLong("industry_id")).thenReturn(2L);
        when(scopeRs.getBoolean("industry_admin")).thenReturn(true);

        when(scopeSpec.param(10L)).thenReturn(scopeSpec);
        when(scopeSpec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<Object> mapper = inv.getArgument(0);
            Object mapped = mapper.mapRow(scopeRs, 0);
            JdbcClient.MappedQuerySpec<Object> scopeQuery = mock(JdbcClient.MappedQuerySpec.class);
            when(scopeQuery.optional()).thenReturn(Optional.ofNullable(mapped));
            return scopeQuery;
        });

        when(lockIndustrySpec.param(2L)).thenReturn(lockIndustrySpec);
        when(lockIndustrySpec.query(Long.class)).thenReturn(idQuery);
        when(idQuery.optional()).thenReturn(Optional.of(2L));

        // Cross-industry read -> 404
        when(oppSpec.params(999L, 2L)).thenReturn(oppSpec);
        when(oppSpec.query(any(RowMapper.class))).thenReturn(oppMissingQuery);
        when(oppMissingQuery.optional()).thenReturn(Optional.empty());

        var service = new OpportunityService(jdbc);
        assertThatThrownBy(() -> service.getIndustryOpportunity(10L, 999L))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(err -> assertThat(((ResponseStatusException) err).getStatusCode())
                        .isEqualTo(HttpStatus.NOT_FOUND));

        // Reopening a full session -> 409 CONFLICT
        when(oppSpec.params(5L, 2L)).thenReturn(oppSpec);
        when(oppSpec.query(String.class)).thenReturn(statusQuery);
        when(statusQuery.optional()).thenReturn(Optional.of("PUBLISHED"));

        ResultSet sessionCapRs = mock(ResultSet.class);
        when(sessionCapRs.getInt("capacity")).thenReturn(10);
        when(sessionCapRs.getInt("booked_count")).thenReturn(10);

        when(sessionSpec.params(9L, 5L, 2L)).thenReturn(sessionSpec);
        when(sessionSpec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<Object> mapper = inv.getArgument(0);
            Object mapped = mapper.mapRow(sessionCapRs, 0);
            JdbcClient.MappedQuerySpec<Object> sessionCapQuery = mock(JdbcClient.MappedQuerySpec.class);
            when(sessionCapQuery.optional()).thenReturn(Optional.ofNullable(mapped));
            return sessionCapQuery;
        });

        assertThatThrownBy(() -> service.updateSessionStatus(10L, 5L, 9L, SessionState.OPEN))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(err -> assertThat(((ResponseStatusException) err).getStatusCode())
                        .isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    @SuppressWarnings("unchecked")
    void collegeAndStudentDiscoveryEnforceTargetCollegeVisibility() {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec spec = mock(JdbcClient.StatementSpec.class);
        var capturedSql = new java.util.ArrayList<String>();
        var capturedParams = new java.util.ArrayList<Object>();
        when(jdbc.sql(anyString())).thenAnswer(inv -> {
            capturedSql.add(inv.getArgument(0));
            return spec;
        });
        when(spec.param(any())).thenAnswer(inv -> {
            capturedParams.add(inv.getArgument(0));
            return spec;
        });
        when(spec.params(any(Object[].class))).thenAnswer(inv -> {
            capturedParams.addAll(java.util.Arrays.asList(inv.getArguments()));
            return spec;
        });
        when(spec.params(any(), any())).thenAnswer(inv -> {
            capturedParams.add(inv.getArgument(0));
            capturedParams.add(inv.getArgument(1));
            return spec;
        });

        JdbcClient.MappedQuerySpec<Long> collegeQuery = mock(JdbcClient.MappedQuerySpec.class);
        when(collegeQuery.optional()).thenReturn(Optional.of(42L));
        when(collegeQuery.single()).thenReturn(0L);
        when(spec.query(Long.class)).thenReturn(collegeQuery);

        JdbcClient.MappedQuerySpec<Object> emptyListQuery = mock(JdbcClient.MappedQuerySpec.class);
        when(emptyListQuery.list()).thenReturn(java.util.List.of());
        when(emptyListQuery.optional()).thenReturn(Optional.empty());
        when(spec.query(any(RowMapper.class))).thenReturn(emptyListQuery);

        var service = new OpportunityService(jdbc);
        var filters = new DiscoveryFilters("", "", "", "", "", "2026-12-01", "2026-12-31", "AVAILABLE_ONLY", 0, 12);

        service.listPublishedForCollege(10L, filters);
        service.listPublishedForStudent(11L, filters);

        assertThat(capturedSql)
                .anySatisfy(sql -> assertThat(sql)
                        .contains("(opp.target_college_id IS NULL OR opp.target_college_id = ?)")
                        .contains("(es.target_college_id IS NULL OR es.target_college_id = ?)"));
        assertThat(capturedParams).contains(42L);

        assertThatThrownBy(() -> service.getPublishedForCollege(10L, 99L))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(err -> assertThat(((ResponseStatusException) err).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        assertThatThrownBy(() -> service.getPublishedForStudent(11L, 99L))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(err -> assertThat(((ResponseStatusException) err).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    private static OpportunitySave validOpportunity(OpportunityStatus status) {
        return new OpportunitySave(
                "CNC Machine Training", ExposureType.SUPERVISED_EQUIPMENT_USAGE,
                "Supervised CNC practice in production facility.",
                DeliveryMode.ON_SITE, "Hyderabad", PricingType.FREE,
                BigDecimal.ZERO, "INR", "Engineering students", "PPE required", status);
    }

    private static SessionSave validSession(SessionState state) {
        return new SessionSave("Morning Batch", "2026-12-20T09:00:00Z", "2026-12-20T12:00:00Z",
                25, PricingType.FREE, BigDecimal.ZERO, "INR", state);
    }

    private static void assertForbidden(Runnable action) {
        assertThatThrownBy(action::run)
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(err -> assertThat(((ResponseStatusException) err).getStatusCode())
                        .isEqualTo(HttpStatus.FORBIDDEN));
    }

    private static void assertBadRequest(Runnable action) {
        assertThatThrownBy(action::run)
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(err -> assertThat(((ResponseStatusException) err).getStatusCode())
                        .isEqualTo(HttpStatus.BAD_REQUEST));
    }
}
