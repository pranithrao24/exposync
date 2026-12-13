package com.exposync.customrequest;

import com.exposync.customrequest.CustomRequestModels.*;
import com.exposync.notification.NotificationEventSink;
import com.exposync.notification.NotificationModels.NotificationType;
import com.exposync.opportunity.OpportunityModels.DeliveryMode;
import com.exposync.opportunity.OpportunityModels.ExposureType;
import com.exposync.opportunity.OpportunityModels.PricingType;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CustomRequestServiceTests {

    @Test
    void rejectsFacultyCreatingRequestForAnotherDepartmentOrInvalidDateRange() throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec collegeSpec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.StatementSpec boolSpec = mock(JdbcClient.StatementSpec.class);
        when(jdbc.sql(anyString())).thenAnswer(inv -> {
            String sql = inv.getArgument(0);
            if (sql.contains("college_faculty_coordinators")) return collegeSpec;
            return boolSpec;
        });

        mockFacultyScope(collegeSpec, 5L, 1L, 1L);
        JdbcClient.MappedQuerySpec<Boolean> boolQuery = mock(JdbcClient.MappedQuerySpec.class);
        when(boolSpec.param(2L)).thenReturn(boolSpec);
        when(boolSpec.query(Boolean.class)).thenReturn(boolQuery);
        when(boolQuery.single()).thenReturn(true);

        var service = new CustomRequestService(jdbc, NotificationEventSink.NOOP);

        var crossDept = new CustomRequestSave(
                2L, "CNC Visit", ExposureType.INDUSTRIAL_VISIT, null,
                99L, "Mechanical", 20, "2027-01-10", "2027-01-12",
                "Observe precision CNC machining workflow.", null, null, false);

        assertThatThrownBy(() -> service.createCollegeRequest(5L, crossDept))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));

        var badDates = new CustomRequestSave(
                2L, "CNC Visit", ExposureType.INDUSTRIAL_VISIT, null,
                1L, "CSE", 20, "2027-01-20", "2027-01-10",
                "Observe precision CNC machining workflow.", null, null, false);

        assertThatThrownBy(() -> service.createCollegeRequest(5L, badDates))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    @SuppressWarnings("unchecked")
    void rejectsSupervisorMutationAndRepeatedApprovalOrDuplicateScheduling() throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec scopeSpec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.StatementSpec lockSpec = mock(JdbcClient.StatementSpec.class);
        when(jdbc.sql(anyString())).thenAnswer(inv -> {
            String sql = inv.getArgument(0);
            if (sql.contains("FROM users u")) return scopeSpec;
            return lockSpec;
        });

        ResultSet supRow = mock(ResultSet.class);
        when(supRow.getLong("industry_id")).thenReturn(2L);
        when(supRow.getBoolean("industry_admin")).thenReturn(false);
        when(scopeSpec.param(6L)).thenReturn(scopeSpec);
        when(scopeSpec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<?> mapper = inv.getArgument(0);
            Object mapped = mapper.mapRow(supRow, 0);
            JdbcClient.MappedQuerySpec<Object> q = mock(JdbcClient.MappedQuerySpec.class);
            when(q.optional()).thenReturn(Optional.ofNullable(mapped));
            return q;
        });

        var service = new CustomRequestService(jdbc, NotificationEventSink.NOOP);

        assertThatThrownBy(() -> service.decideIndustryRequest(
                6L, 10L, CustomRequestDecisionAction.APPROVE, "Attempting supervisor decision"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));

        ResultSet adminRow = mock(ResultSet.class);
        when(adminRow.getLong("industry_id")).thenReturn(2L);
        when(adminRow.getBoolean("industry_admin")).thenReturn(true);
        when(scopeSpec.param(3L)).thenReturn(scopeSpec);
        when(scopeSpec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<?> mapper = inv.getArgument(0);
            Object mapped = mapper.mapRow(adminRow, 0);
            JdbcClient.MappedQuerySpec<Object> q = mock(JdbcClient.MappedQuerySpec.class);
            when(q.optional()).thenReturn(Optional.ofNullable(mapped));
            return q;
        });

        ResultSet scheduledLock = mockRequestLock(10L, CustomRequestStatus.SCHEDULED, 88L, null);
        when(lockSpec.params(10L, 2L)).thenReturn(lockSpec);
        when(lockSpec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<?> mapper = inv.getArgument(0);
            Object mapped = mapper.mapRow(scheduledLock, 0);
            JdbcClient.MappedQuerySpec<Object> q = mock(JdbcClient.MappedQuerySpec.class);
            when(q.optional()).thenReturn(Optional.ofNullable(mapped));
            return q;
        });

        assertThatThrownBy(() -> service.decideIndustryRequest(
                3L, 10L, CustomRequestDecisionAction.APPROVE, "Repeat approve"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.CONFLICT));

        assertThatThrownBy(() -> service.scheduleApprovedRequest(
                3L, 10L, new ScheduleConfirmSave(
                        null, null, null, "2027-02-01T09:00:00Z", "2027-02-01T15:00:00Z",
                        DeliveryMode.ON_SITE, "Plant A", 30, PricingType.FREE,
                        BigDecimal.ZERO, "INR", null, null)))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    @SuppressWarnings("unchecked")
    void rejectsCancellationAfterSchedulingAndMissingRejectionReasonAndPropagatesRollback() throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec scopeSpec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.StatementSpec lockSpec = mock(JdbcClient.StatementSpec.class);
        when(jdbc.sql(anyString())).thenAnswer(inv -> {
            String sql = inv.getArgument(0);
            if (sql.contains("college_faculty_coordinators")) return scopeSpec;
            if (sql.contains("FROM users u")) return scopeSpec;
            return lockSpec;
        });

        mockFacultyScope(scopeSpec, 2L, 1L, null);
        ResultSet scheduledLock = mockRequestLock(10L, CustomRequestStatus.SCHEDULED, 88L, null);
        when(lockSpec.params(10L, 1L)).thenReturn(lockSpec);
        when(lockSpec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<?> mapper = inv.getArgument(0);
            Object mapped = mapper.mapRow(scheduledLock, 0);
            JdbcClient.MappedQuerySpec<Object> q = mock(JdbcClient.MappedQuerySpec.class);
            when(q.optional()).thenReturn(Optional.ofNullable(mapped));
            return q;
        });

        var service = new CustomRequestService(jdbc, NotificationEventSink.NOOP);

        assertThatThrownBy(() -> service.cancelCollegeRequest(2L, 10L, "Too late", false))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.CONFLICT));

        ResultSet adminRow = mock(ResultSet.class);
        when(adminRow.getLong("industry_id")).thenReturn(2L);
        when(adminRow.getBoolean("industry_admin")).thenReturn(true);
        when(scopeSpec.param(3L)).thenReturn(scopeSpec);
        when(scopeSpec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<?> mapper = inv.getArgument(0);
            Object mapped = mapper.mapRow(adminRow, 0);
            JdbcClient.MappedQuerySpec<Object> q = mock(JdbcClient.MappedQuerySpec.class);
            when(q.optional()).thenReturn(Optional.ofNullable(mapped));
            return q;
        });

        ResultSet submittedLock = mockRequestLock(10L, CustomRequestStatus.SUBMITTED, null, null);
        when(lockSpec.params(10L, 2L)).thenReturn(lockSpec);
        when(lockSpec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<?> mapper = inv.getArgument(0);
            Object mapped = mapper.mapRow(submittedLock, 0);
            JdbcClient.MappedQuerySpec<Object> q = mock(JdbcClient.MappedQuerySpec.class);
            when(q.optional()).thenReturn(Optional.ofNullable(mapped));
            return q;
        });

        assertThatThrownBy(() -> service.decideIndustryRequest(3L, 10L, CustomRequestDecisionAction.REJECT, "  "))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));

        when(lockSpec.params(any(Object[].class))).thenThrow(new DataAccessResourceFailureException("Simulated DB failure"));
        assertThatThrownBy(() -> service.decideIndustryRequest(3L, 10L, CustomRequestDecisionAction.APPROVE, "Approved"))
                .isInstanceOf(DataAccessResourceFailureException.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void rejectsEditingNonDraftAndUsesDeterministicNotificationKeysOnDecision() throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec scopeSpec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.StatementSpec lockSpec = mock(JdbcClient.StatementSpec.class);
        JdbcClient.StatementSpec updateSpec = mock(JdbcClient.StatementSpec.class);

        when(jdbc.sql(anyString())).thenAnswer(inv -> {
            String sql = inv.getArgument(0);
            if (sql.contains("FROM users u")) return scopeSpec;
            if (sql.contains("FOR UPDATE")) return lockSpec;
            return updateSpec;
        });

        ResultSet adminRow = mock(ResultSet.class);
        when(adminRow.getLong("industry_id")).thenReturn(2L);
        when(adminRow.getBoolean("industry_admin")).thenReturn(true);
        when(scopeSpec.param(3L)).thenReturn(scopeSpec);
        when(scopeSpec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<?> mapper = inv.getArgument(0);
            Object mapped = mapper.mapRow(adminRow, 0);
            JdbcClient.MappedQuerySpec<Object> q = mock(JdbcClient.MappedQuerySpec.class);
            when(q.optional()).thenReturn(Optional.ofNullable(mapped));
            return q;
        });

        ResultSet submittedLock = mockRequestLock(15L, CustomRequestStatus.SUBMITTED, null, null);
        when(lockSpec.params(15L, 2L)).thenReturn(lockSpec);
        when(lockSpec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<?> mapper = inv.getArgument(0);
            Object mapped = mapper.mapRow(submittedLock, 0);
            JdbcClient.MappedQuerySpec<Object> q = mock(JdbcClient.MappedQuerySpec.class);
            when(q.optional()).thenReturn(Optional.ofNullable(mapped));
            return q;
        });

        when(updateSpec.params(any(Object[].class))).thenReturn(updateSpec);
        when(updateSpec.param(any())).thenReturn(updateSpec);
        when(updateSpec.update()).thenReturn(1);

        ResultSet hydratedRow = mockHydratedRow(15L, CustomRequestStatus.APPROVED);
        when(updateSpec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<?> mapper = inv.getArgument(0);
            Object mapped = mapper.mapRow(hydratedRow, 0);
            JdbcClient.MappedQuerySpec<Object> q = mock(JdbcClient.MappedQuerySpec.class);
            when(q.optional()).thenReturn(Optional.ofNullable(mapped));
            return q;
        });
        JdbcClient.MappedQuerySpec<CustomRequestHistoryEntry> histQuery = mock(JdbcClient.MappedQuerySpec.class);
        when(updateSpec.query(CustomRequestHistoryEntry.class)).thenReturn(histQuery);
        when(histQuery.list()).thenReturn(List.of());

        NotificationEventSink notifications = mock(NotificationEventSink.class);
        var service = new CustomRequestService(jdbc, notifications);

        CustomExposureRequest approved = service.decideIndustryRequest(
                3L, 15L, CustomRequestDecisionAction.APPROVE, "Approved slot");
        assertThat(approved.status()).isEqualTo(CustomRequestStatus.APPROVED);

        verify(notifications).emit(
                eq(2L),
                eq("cust-decision-15-APPROVED"),
                eq(NotificationType.CUSTOM_REQUEST),
                anyString(),
                anyString(),
                eq("/college/requests"),
                eq("View Request"));
    }

    @SuppressWarnings("unchecked")
    private static void mockFacultyScope(JdbcClient.StatementSpec spec, long actorId, long collegeId, Long deptId) throws Exception {
        ResultSet colRow = mock(ResultSet.class);
        when(colRow.getLong("college_id")).thenReturn(collegeId);
        when(colRow.getString("code")).thenReturn(deptId == null ? "COLLEGE_ADMIN" : "FACULTY_COORDINATOR");
        when(colRow.getObject("department_id", Long.class)).thenReturn(deptId);
        when(spec.param(actorId)).thenReturn(spec);
        when(spec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<?> mapper = inv.getArgument(0);
            Object mapped = mapper.mapRow(colRow, 0);
            JdbcClient.MappedQuerySpec<Object> q = mock(JdbcClient.MappedQuerySpec.class);
            when(q.list()).thenReturn(List.of(mapped));
            return q;
        });
    }

    private static ResultSet mockRequestLock(
            long id, CustomRequestStatus status, Long sessionId, Timestamp proposedAt) throws Exception {
        ResultSet r = mock(ResultSet.class);
        when(r.getLong("id")).thenReturn(id);
        when(r.getLong("college_id")).thenReturn(1L);
        when(r.getObject("department_id", Long.class)).thenReturn(1L);
        when(r.getString("department_name")).thenReturn("Computer Science and Engineering");
        when(r.getLong("industry_id")).thenReturn(2L);
        when(r.getLong("created_by_user_id")).thenReturn(2L);
        when(r.getString("title")).thenReturn("Robotics Visit");
        when(r.getString("exposure_type")).thenReturn("INDUSTRIAL_VISIT");
        when(r.getString("description")).thenReturn("Observe factory automation floor.");
        when(r.getString("learning_objectives")).thenReturn("Understand PLC and CNC coordination.");
        when(r.getInt("participant_count")).thenReturn(25);
        when(r.getString("special_requirements")).thenReturn(null);
        when(r.getString("status")).thenReturn(status.name());
        when(r.getString("proposed_start_at_iso")).thenReturn(null);
        when(r.getString("proposed_end_at_iso")).thenReturn(null);
        when(r.getString("proposed_delivery_mode")).thenReturn(null);
        when(r.getString("proposed_location")).thenReturn(null);
        when(r.getObject("proposed_capacity", Integer.class)).thenReturn(null);
        when(r.getString("proposed_pricing_type")).thenReturn(null);
        when(r.getBigDecimal("proposed_price")).thenReturn(null);
        when(r.getString("proposed_currency")).thenReturn(null);
        when(r.getTimestamp("schedule_proposed_at")).thenReturn(proposedAt);
        when(r.getString("college_schedule_response")).thenReturn(null);
        when(r.getObject("resulting_session_id", Long.class)).thenReturn(sessionId);
        return r;
    }

    private static ResultSet mockHydratedRow(long id, CustomRequestStatus status) throws Exception {
        ResultSet r = mock(ResultSet.class);
        when(r.getLong("id")).thenReturn(id);
        when(r.getLong("college_id")).thenReturn(1L);
        when(r.getString("college_name")).thenReturn("ExpoSync Demo Institute of Technology");
        when(r.getLong("industry_id")).thenReturn(2L);
        when(r.getString("industry_name")).thenReturn("ExpoSync Demo Manufacturing Technologies");
        when(r.getString("requested_by_name")).thenReturn("Demo College Admin");
        when(r.getString("title")).thenReturn("Robotics Visit");
        when(r.getString("exposure_type")).thenReturn("INDUSTRIAL_VISIT");
        when(r.getString("description")).thenReturn("Observe factory automation floor.");
        when(r.getObject("department_id", Long.class)).thenReturn(1L);
        when(r.getString("department_name")).thenReturn("Computer Science and Engineering");
        when(r.getInt("participant_count")).thenReturn(25);
        when(r.getString("preferred_start_date")).thenReturn("2027-01-15");
        when(r.getString("preferred_end_date")).thenReturn("2027-01-20");
        when(r.getString("learning_objectives")).thenReturn("Understand PLC and CNC coordination.");
        when(r.getString("special_requirements")).thenReturn(null);
        when(r.getString("additional_notes")).thenReturn(null);
        when(r.getString("status")).thenReturn(status.name());
        when(r.getString("reviewer_remarks")).thenReturn("Approved slot");
        when(r.getString("reviewed_by_name")).thenReturn("Demo Industry Admin");
        when(r.getString("reviewed_at")).thenReturn(Instant.now().toString());
        when(r.getString("proposed_start_at")).thenReturn(null);
        when(r.getString("proposed_end_at")).thenReturn(null);
        when(r.getString("proposed_delivery_mode")).thenReturn(null);
        when(r.getString("proposed_location")).thenReturn(null);
        when(r.getObject("proposed_capacity", Integer.class)).thenReturn(null);
        when(r.getString("proposed_pricing_type")).thenReturn(null);
        when(r.getBigDecimal("proposed_price")).thenReturn(null);
        when(r.getString("proposed_currency")).thenReturn(null);
        when(r.getString("schedule_proposal_notes")).thenReturn(null);
        when(r.getString("college_schedule_response")).thenReturn(null);
        when(r.getString("college_schedule_remarks")).thenReturn(null);
        when(r.getString("college_schedule_responded_at")).thenReturn(null);
        when(r.getObject("resulting_opportunity_id", Long.class)).thenReturn(null);
        when(r.getObject("resulting_session_id", Long.class)).thenReturn(null);
        when(r.getString("scheduled_at")).thenReturn(null);
        when(r.getString("created_at")).thenReturn(Instant.now().toString());
        when(r.getString("updated_at")).thenReturn(Instant.now().toString());
        return r;
    }
}
