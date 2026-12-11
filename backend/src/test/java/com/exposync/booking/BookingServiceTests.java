package com.exposync.booking;

import com.exposync.booking.BookingModels.*;
import com.exposync.opportunity.OpportunityModels.ExposureType;
import com.exposync.opportunity.OpportunityModels.PricingType;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class BookingServiceTests {

    @Test
    @SuppressWarnings("unchecked")
    void industrySupervisorCannotMutateParticipationOrBookingsAndFacultyCoordinatorIsDepartmentRestricted() throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec spec = mock(JdbcClient.StatementSpec.class);
        when(jdbc.sql(anyString())).thenReturn(spec);
        when(spec.param(any())).thenReturn(spec);
        when(spec.params(any(Object[].class))).thenReturn(spec);
        when(spec.params(any(), any())).thenReturn(spec);

        ResultSet industryRs = mock(ResultSet.class);
        when(industryRs.getLong("industry_id")).thenReturn(2L);
        when(industryRs.getBoolean("industry_admin")).thenReturn(false);

        when(spec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<Object> mapper = inv.getArgument(0);
            Object mapped = mapper.mapRow(industryRs, 0);
            JdbcClient.MappedQuerySpec<Object> query = mock(JdbcClient.MappedQuerySpec.class);
            when(query.optional()).thenReturn(Optional.ofNullable(mapped));
            return query;
        });

        var service = new BookingService(jdbc);
        assertStatus(HttpStatus.FORBIDDEN,
                () -> service.decideIndustryParticipationRequest(20L, 1L, ParticipationDecisionAction.APPROVE, "OK"));
        assertStatus(HttpStatus.FORBIDDEN,
                () -> service.decideIndustryBooking(20L, 1L, BookingDecisionAction.CONFIRM, "OK"));
        assertStatus(HttpStatus.FORBIDDEN,
                () -> service.cancelIndustryBooking(20L, 1L, "Cancelled"));

        // Faculty coordinator trying to create booking for a different department
        JdbcClient colJdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec colSpec = mock(JdbcClient.StatementSpec.class);
        when(colJdbc.sql(anyString())).thenReturn(colSpec);
        when(colSpec.param(any())).thenReturn(colSpec);
        when(colSpec.params(any(Object[].class))).thenReturn(colSpec);

        ResultSet colRs = mock(ResultSet.class);
        when(colRs.getLong("college_id")).thenReturn(3L);
        when(colRs.getString("code")).thenReturn("FACULTY_COORDINATOR");
        when(colRs.getObject("department_id", Long.class)).thenReturn(77L);

        when(colSpec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<Object> mapper = inv.getArgument(0);
            Object mapped = mapper.mapRow(colRs, 0);
            JdbcClient.MappedQuerySpec<Object> query = mock(JdbcClient.MappedQuerySpec.class);
            when(query.list()).thenReturn(List.of(mapped));
            return query;
        });

        var colService = new BookingService(colJdbc);
        assertStatus(HttpStatus.FORBIDDEN, () -> colService.createCollegeBooking(30L, new CollegeBookingCreate(
                5L, 9L, 88L, "CSE", 1, List.of(10L), null, null, true)));
    }

    @Test
    @SuppressWarnings("unchecked")
    void preventsDuplicateActiveParticipationRequestAndInvalidWithdraw() throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec spec = mock(JdbcClient.StatementSpec.class);
        when(jdbc.sql(anyString())).thenReturn(spec);
        when(spec.param(any())).thenReturn(spec);
        when(spec.params(any(), any(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(spec);
        when(spec.params(any(), any())).thenReturn(spec);

        JdbcClient.MappedQuerySpec<Long> scopeQuery = mock(JdbcClient.MappedQuerySpec.class);
        when(scopeQuery.optional()).thenReturn(Optional.of(3L));
        when(spec.query(Long.class)).thenReturn(scopeQuery);

        ResultSet oppRs = mock(ResultSet.class);
        when(oppRs.getLong("id")).thenReturn(5L);
        when(oppRs.getLong("industry_id")).thenReturn(2L);
        when(oppRs.getLong("opportunity_id")).thenReturn(5L);
        when(oppRs.getInt("capacity")).thenReturn(10);
        when(oppRs.getInt("booked_count")).thenReturn(0);
        when(oppRs.getString("pricing_type")).thenReturn("FREE");
        when(oppRs.getBigDecimal("price")).thenReturn(BigDecimal.ZERO);
        when(oppRs.getString("currency")).thenReturn("INR");
        when(oppRs.getString("state")).thenReturn("OPEN");
        when(oppRs.getBoolean("upcoming")).thenReturn(true);

        when(spec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<Object> mapper = inv.getArgument(0);
            Object mapped = mapper.mapRow(oppRs, 0);
            JdbcClient.MappedQuerySpec<Object> q = mock(JdbcClient.MappedQuerySpec.class);
            when(q.optional()).thenReturn(Optional.ofNullable(mapped));
            return q;
        });

        when(spec.update()).thenThrow(new DuplicateKeyException("uk_pr_active_dedupe"));

        var service = new BookingService(jdbc);
        assertStatus(HttpStatus.CONFLICT, () -> service.submitParticipationRequest(10L, new ParticipationSubmit(
                5L, 9L, "Need practical CNC experience in plant operations.",
                "Learn lathe calibration, QA checks and floor safety.", null, true, true)));

        // Already approved request cannot be withdrawn
        JdbcClient.MappedQuerySpec<String> statusQuery = mock(JdbcClient.MappedQuerySpec.class);
        when(statusQuery.optional()).thenReturn(Optional.of("APPROVED"));
        when(spec.query(String.class)).thenReturn(statusQuery);

        assertStatus(HttpStatus.CONFLICT, () -> service.withdrawParticipationRequest(10L, 31L));
    }

    @Test
    @SuppressWarnings("unchecked")
    void enforcesStudentSingleCancelAndPaidBookingConfirmationRules() throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec spec = mock(JdbcClient.StatementSpec.class);
        when(jdbc.sql(anyString())).thenReturn(spec);
        when(spec.param(any())).thenReturn(spec);
        when(spec.params(any(), any())).thenReturn(spec);

        JdbcClient.MappedQuerySpec<Long> longQuery = mock(JdbcClient.MappedQuerySpec.class);
        when(longQuery.optional()).thenReturn(Optional.of(3L));
        when(spec.query(Long.class)).thenReturn(longQuery);

        ResultSet groupLockRs = mock(ResultSet.class);
        when(groupLockRs.getLong("id")).thenReturn(41L);
        when(groupLockRs.getLong("session_id")).thenReturn(9L);
        when(groupLockRs.getLong("industry_id")).thenReturn(2L);
        when(groupLockRs.getLong("college_id")).thenReturn(3L);
        when(groupLockRs.getObject("department_id", Long.class)).thenReturn(7L);
        when(groupLockRs.getInt("participant_count")).thenReturn(5);
        when(groupLockRs.getString("pricing_type")).thenReturn("PAID");
        when(groupLockRs.getString("booking_status")).thenReturn("APPROVED");
        when(groupLockRs.getString("payment_status")).thenReturn("PENDING");
        when(groupLockRs.getBoolean("seats_reserved")).thenReturn(true);

        when(spec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<Object> mapper = inv.getArgument(0);
            Object mapped = mapper.mapRow(groupLockRs, 0);
            JdbcClient.MappedQuerySpec<Object> q = mock(JdbcClient.MappedQuerySpec.class);
            when(q.optional()).thenReturn(Optional.ofNullable(mapped));
            return q;
        });

        var service = new BookingService(jdbc);
        // Student cannot cancel a college group booking
        assertStatus(HttpStatus.CONFLICT,
                () -> service.cancelStudentBooking(10L, 41L, "Cannot attend session"));

        // Industry cannot force-confirm a PAID booking that is already APPROVED with PENDING payment
        ResultSet indScopeRs = mock(ResultSet.class);
        when(indScopeRs.getLong("industry_id")).thenReturn(2L);
        when(indScopeRs.getBoolean("industry_admin")).thenReturn(true);
        when(indScopeRs.getLong("id")).thenReturn(41L);
        when(indScopeRs.getLong("session_id")).thenReturn(9L);
        when(indScopeRs.getLong("college_id")).thenReturn(3L);
        when(indScopeRs.getObject("department_id", Long.class)).thenReturn(7L);
        when(indScopeRs.getInt("participant_count")).thenReturn(2);
        when(indScopeRs.getString("pricing_type")).thenReturn("PAID");
        when(indScopeRs.getString("booking_status")).thenReturn("APPROVED");
        when(indScopeRs.getString("payment_status")).thenReturn("PENDING");
        when(indScopeRs.getBoolean("seats_reserved")).thenReturn(true);

        when(spec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<Object> mapper = inv.getArgument(0);
            Object mapped = mapper.mapRow(indScopeRs, 0);
            JdbcClient.MappedQuerySpec<Object> q = mock(JdbcClient.MappedQuerySpec.class);
            when(q.optional()).thenReturn(Optional.ofNullable(mapped));
            return q;
        });

        assertStatus(HttpStatus.CONFLICT,
                () -> service.decideIndustryBooking(20L, 41L, BookingDecisionAction.CONFIRM, "Confirming"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void enforcesCrossTenantNotFoundAndCapacityOverflowConflict() throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec spec = mock(JdbcClient.StatementSpec.class);
        when(jdbc.sql(anyString())).thenReturn(spec);
        when(spec.param(any())).thenReturn(spec);
        when(spec.params(any(Object[].class))).thenReturn(spec);
        when(spec.params(any(), any())).thenReturn(spec);

        ResultSet scopeRs = mock(ResultSet.class);
        when(scopeRs.getLong("college_id")).thenReturn(3L);
        when(scopeRs.getString("code")).thenReturn("COLLEGE_ADMIN");
        when(scopeRs.getObject("department_id", Long.class)).thenReturn(null);
        when(scopeRs.getLong("industry_id")).thenReturn(2L);
        when(scopeRs.getBoolean("industry_admin")).thenReturn(true);

        when(spec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<Object> mapper = inv.getArgument(0);
            JdbcClient.MappedQuerySpec<Object> q = mock(JdbcClient.MappedQuerySpec.class);
            when(q.list()).thenAnswer(ignored -> List.of(mapper.mapRow(scopeRs, 0)));
            when(q.optional()).thenReturn(Optional.empty());
            return q;
        });

        var service = new BookingService(jdbc);
        // Cross-college / cross-industry access returns 404 NOT_FOUND
        assertStatus(HttpStatus.NOT_FOUND, () -> service.getCollegeBooking(30L, 999L));
        assertStatus(HttpStatus.NOT_FOUND, () -> service.submitCollegeBookingDraft(30L, 999L));

        // Free session with capacity full triggers 409 CONFLICT
        ResultSet fullRs = mock(ResultSet.class);
        when(fullRs.getLong("college_id")).thenReturn(3L);
        when(fullRs.getString("code")).thenReturn("COLLEGE_ADMIN");
        when(fullRs.getObject("department_id", Long.class)).thenReturn(null);
        when(fullRs.getLong("id")).thenReturn(9L);
        when(fullRs.getLong("opportunity_id")).thenReturn(5L);
        when(fullRs.getLong("industry_id")).thenReturn(2L);
        when(fullRs.getInt("capacity")).thenReturn(10);
        when(fullRs.getInt("booked_count")).thenReturn(9);
        when(fullRs.getString("pricing_type")).thenReturn("FREE");
        when(fullRs.getBigDecimal("price")).thenReturn(BigDecimal.ZERO);
        when(fullRs.getString("currency")).thenReturn("INR");
        when(fullRs.getString("state")).thenReturn("OPEN");
        when(fullRs.getBoolean("upcoming")).thenReturn(true);

        when(spec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<Object> mapper = inv.getArgument(0);
            Object mapped = mapper.mapRow(fullRs, 0);
            JdbcClient.MappedQuerySpec<Object> q = mock(JdbcClient.MappedQuerySpec.class);
            when(q.list()).thenReturn(List.of(mapped));
            when(q.optional()).thenReturn(Optional.ofNullable(mapped));
            return q;
        });

        assertStatus(HttpStatus.CONFLICT, () -> service.createCollegeBooking(30L, new CollegeBookingCreate(
                5L, 9L, null, "Computer Science", 2, List.of(), null, null, true)));
    }

    @Test
    @SuppressWarnings("unchecked")
    void releasesSeatsOnceAndMarksHistoryOnCancellation() throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec spec = mock(JdbcClient.StatementSpec.class);
        when(jdbc.sql(anyString())).thenReturn(spec);
        when(spec.param(any())).thenReturn(spec);
        when(spec.params(any(Object[].class))).thenReturn(spec);
        when(spec.params(any(), any())).thenReturn(spec);
        when(spec.params(any(), any(), any())).thenReturn(spec);
        when(spec.params(any(), any(), any(), any())).thenReturn(spec);
        when(spec.params(any(), any(), any(), any(), any())).thenReturn(spec);

        JdbcClient.MappedQuerySpec<Long> sessionLockQuery = mock(JdbcClient.MappedQuerySpec.class);
        when(sessionLockQuery.single()).thenReturn(9L);
        when(spec.query(Long.class)).thenReturn(sessionLockQuery);

        JdbcClient.MappedQuerySpec<BookingParticipant> participantQuery = mock(JdbcClient.MappedQuerySpec.class);
        when(participantQuery.list()).thenReturn(List.of());
        when(spec.query(BookingParticipant.class)).thenReturn(participantQuery);

        JdbcClient.MappedQuerySpec<BookingHistoryEntry> historyQuery = mock(JdbcClient.MappedQuerySpec.class);
        when(historyQuery.list()).thenReturn(List.of(
                new BookingHistoryEntry(1L, 30L, "College Admin", "REQUESTED", "CANCELLED", "Cancelled", "2026-12-11T10:00:00Z")));
        when(spec.query(BookingHistoryEntry.class)).thenReturn(historyQuery);

        ResultSet rs = mock(ResultSet.class);
        when(rs.getLong("college_id")).thenReturn(3L);
        when(rs.getString("code")).thenReturn("COLLEGE_ADMIN");
        when(rs.getObject("department_id", Long.class)).thenReturn(null);
        when(rs.getLong("id")).thenReturn(41L);
        when(rs.getLong("session_id")).thenReturn(9L);
        when(rs.getLong("industry_id")).thenReturn(2L);
        when(rs.getInt("participant_count")).thenReturn(3);
        when(rs.getString("pricing_type")).thenReturn("FREE");
        when(rs.getString("booking_status")).thenReturn("REQUESTED");
        when(rs.getString("payment_status")).thenReturn("NOT_REQUIRED");
        when(rs.getBoolean("seats_reserved")).thenReturn(true);
        when(rs.getString("booking_reference")).thenReturn("EXP-CANCEL1234");
        when(rs.getLong("opportunity_id")).thenReturn(5L);
        when(rs.getString("opportunity_title")).thenReturn("Precision CNC");
        when(rs.getString("exposure_type")).thenReturn(ExposureType.INDUSTRIAL_VISIT.name());
        when(rs.getString("industry_name")).thenReturn("Edunet");
        when(rs.getString("college_name")).thenReturn("VNR College");
        when(rs.getString("session_title")).thenReturn("Batch A");
        when(rs.getString("session_start_at")).thenReturn("2026-12-20T09:00:00Z");
        when(rs.getString("session_end_at")).thenReturn("2026-12-20T12:00:00Z");
        when(rs.getInt("session_capacity")).thenReturn(10);
        when(rs.getInt("session_booked_count")).thenReturn(0);
        when(rs.getString("location")).thenReturn("Plant 2");
        when(rs.getString("department_name")).thenReturn("Mechanical");
        when(rs.getBigDecimal("per_participant_fee")).thenReturn(BigDecimal.ZERO);
        when(rs.getBigDecimal("total_amount")).thenReturn(BigDecimal.ZERO);
        when(rs.getString("currency")).thenReturn("INR");
        when(rs.getString("created_at")).thenReturn("2026-12-11T10:00:00Z");
        when(rs.getString("updated_at")).thenReturn("2026-12-11T10:05:00Z");

        when(spec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<Object> mapper = inv.getArgument(0);
            Object mapped = mapper.mapRow(rs, 0);
            JdbcClient.MappedQuerySpec<Object> q = mock(JdbcClient.MappedQuerySpec.class);
            when(q.list()).thenReturn(List.of(mapped));
            when(q.optional()).thenReturn(Optional.ofNullable(mapped));
            return q;
        });

        var service = new BookingService(jdbc);
        Booking cancelled = service.cancelCollegeBooking(30L, 41L, "Schedule shifted");
        assertThat(cancelled.bookingReference()).isEqualTo("EXP-CANCEL1234");
        verify(spec, atLeastOnce()).update();

        // Repeated cancellation when already CANCELLED throws 409 CONFLICT and does not decrement seats again
        when(rs.getString("booking_status")).thenReturn("CANCELLED");
        when(rs.getBoolean("seats_reserved")).thenReturn(false);
        assertStatus(HttpStatus.CONFLICT, () -> service.cancelCollegeBooking(30L, 41L, "Repeated attempt"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void industryCannotBypassCollegeNominationOnParticipationRequest() throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec spec = mock(JdbcClient.StatementSpec.class);
        when(jdbc.sql(anyString())).thenReturn(spec);
        when(spec.param(any())).thenReturn(spec);
        when(spec.params(any(), any())).thenReturn(spec);

        ResultSet scopeRs = mock(ResultSet.class);
        when(scopeRs.getLong("industry_id")).thenReturn(2L);
        when(scopeRs.getBoolean("industry_admin")).thenReturn(true);

        when(spec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<Object> mapper = inv.getArgument(0);
            Object mapped = mapper.mapRow(scopeRs, 0);
            JdbcClient.MappedQuerySpec<Object> query = mock(JdbcClient.MappedQuerySpec.class);
            when(query.optional()).thenReturn(Optional.ofNullable(mapped));
            return query;
        });

        JdbcClient.MappedQuerySpec<String> statusQuery = mock(JdbcClient.MappedQuerySpec.class);
        when(statusQuery.optional()).thenReturn(Optional.of("SUBMITTED"));
        when(spec.query(String.class)).thenReturn(statusQuery);

        var service = new BookingService(jdbc);
        assertStatus(HttpStatus.CONFLICT,
                () -> service.decideIndustryParticipationRequest(20L, 31L, ParticipationDecisionAction.APPROVE, "Skip college"));

        when(statusQuery.optional()).thenReturn(Optional.of("UNDER_REVIEW"));
        assertStatus(HttpStatus.CONFLICT,
                () -> service.decideIndustryParticipationRequest(20L, 31L, ParticipationDecisionAction.APPROVE, "Skip review"));
    }

    private static void assertStatus(HttpStatus status, org.assertj.core.api.ThrowableAssert.ThrowingCallable action) {
        assertThatThrownBy(action)
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(status);
    }
}
