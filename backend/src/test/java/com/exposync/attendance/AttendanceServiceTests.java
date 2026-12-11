package com.exposync.attendance;

import com.exposync.attendance.AttendanceModels.*;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.web.server.ResponseStatusException;

import java.sql.ResultSet;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class AttendanceServiceTests {
    private static final DateTimeFormatter UTC = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'").withZone(ZoneOffset.UTC);

    @Test
    @SuppressWarnings("unchecked")
    void enforcesIndustryMentorReadOnlyAndSupervisorCannotFinalizeOrReviewCorrections() throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec spec = mock(JdbcClient.StatementSpec.class);
        when(jdbc.sql(anyString())).thenReturn(spec);
        when(spec.param(any())).thenReturn(spec);
        when(spec.params(any(), any())).thenReturn(spec);

        ResultSet mentorRs = mock(ResultSet.class);
        when(mentorRs.getLong("industry_id")).thenReturn(2L);
        when(mentorRs.getString("code")).thenReturn("INDUSTRY_MENTOR");

        when(spec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<Object> mapper = inv.getArgument(0);
            JdbcClient.MappedQuerySpec<Object> query = mock(JdbcClient.MappedQuerySpec.class);
            when(query.list()).thenAnswer(ignored -> List.of(mapper.mapRow(mentorRs, 0)));
            when(query.optional()).thenAnswer(ignored -> Optional.ofNullable(mapper.mapRow(mentorRs, 0)));
            return query;
        });

        var tokenService = new AttendanceQrTokenService(new MockEnvironment());
        var service = new AttendanceService(jdbc, tokenService);

        assertStatus(HttpStatus.FORBIDDEN, () -> service.openAttendanceWindow(25L, 9L));
        assertStatus(HttpStatus.FORBIDDEN, () -> service.issueSessionQr(25L, 9L, false));
        assertStatus(HttpStatus.FORBIDDEN, () -> service.verifyParticipantQr(25L, 9L, "opaque_tok_1234", QrAction.CHECK_IN));
        assertStatus(HttpStatus.FORBIDDEN, () -> service.markManualAttendance(25L, 101L, AttendanceStatus.CHECKED_IN, "Marked by mentor"));
        assertStatus(HttpStatus.FORBIDDEN, () -> service.finalizeSessionAttendance(25L, 9L));

        // Supervisor can mark/issue QR, CANNOT finalize or decide corrections
        when(mentorRs.getString("code")).thenReturn("INDUSTRY_SUPERVISOR");
        assertStatus(HttpStatus.FORBIDDEN, () -> service.finalizeSessionAttendance(26L, 9L));
        assertStatus(HttpStatus.FORBIDDEN, () -> service.decideAttendanceCorrection(
                26L, 101L, AttendanceCorrectionStatus.APPROVED, "Supervisor attempt"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void rejectsInvalidExpiredRevokedAndUnrelatedStudentQrSubmissions() throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec spec = mock(JdbcClient.StatementSpec.class);
        when(jdbc.sql(anyString())).thenReturn(spec);
        when(spec.param(any())).thenReturn(spec);
        when(spec.params(any(), any())).thenReturn(spec);
        when(spec.params(any(), any(), any())).thenReturn(spec);

        JdbcClient.MappedQuerySpec<Long> longQuery = mock(JdbcClient.MappedQuerySpec.class);
        when(longQuery.optional()).thenReturn(Optional.of(1L));
        when(spec.query(Long.class)).thenReturn(longQuery);

        ResultSet rs = mock(ResultSet.class);
        when(rs.getLong("id")).thenReturn(55L);
        when(rs.getString("token_type")).thenReturn("PARTICIPANT_QR");
        when(rs.getLong("industry_id")).thenReturn(2L);
        when(rs.getLong("session_id")).thenReturn(9L);
        when(rs.getObject("booking_id", Long.class)).thenReturn(41L);
        when(rs.getObject("student_user_id", Long.class)).thenReturn(10L);
        when(rs.getBoolean("revoked")).thenReturn(false);
        when(rs.getBoolean("expired")).thenReturn(false);

        when(spec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<Object> mapper = inv.getArgument(0);
            JdbcClient.MappedQuerySpec<Object> query = mock(JdbcClient.MappedQuerySpec.class);
            when(query.optional()).thenAnswer(ignored -> Optional.ofNullable(mapper.mapRow(rs, 0)));
            return query;
        });

        var tokenService = new AttendanceQrTokenService(new MockEnvironment());
        var service = new AttendanceService(jdbc, tokenService);

        // Participant QR rejected on student session-QR submit endpoint
        assertStatus(HttpStatus.BAD_REQUEST, () -> service.submitStudentSessionQr(10L, "token_value_123456", QrAction.CHECK_IN));

        // Revoked SESSION_QR rejected
        when(rs.getString("token_type")).thenReturn("SESSION_QR");
        when(rs.getBoolean("revoked")).thenReturn(true);
        assertStatus(HttpStatus.CONFLICT, () -> service.submitStudentSessionQr(10L, "token_value_123456", QrAction.CHECK_IN));

        // Expired SESSION_QR rejected
        when(rs.getBoolean("revoked")).thenReturn(false);
        when(rs.getBoolean("expired")).thenReturn(true);
        assertStatus(HttpStatus.CONFLICT, () -> service.submitStudentSessionQr(10L, "token_value_123456", QrAction.CHECK_IN));

        // Unknown token digest -> 400 BAD_REQUEST
        when(spec.query(any(RowMapper.class))).thenAnswer(inv -> {
            JdbcClient.MappedQuerySpec<Object> query = mock(JdbcClient.MappedQuerySpec.class);
            when(query.optional()).thenReturn(Optional.empty());
            return query;
        });
        assertStatus(HttpStatus.BAD_REQUEST, () -> service.submitStudentSessionQr(10L, "unknown_token_12345", QrAction.CHECK_IN));
    }

    @Test
    @SuppressWarnings("unchecked")
    void rejectsWrongSessionOnVerifyAndPreventsManualEditsAfterFinalization() throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec spec = mock(JdbcClient.StatementSpec.class);
        when(jdbc.sql(anyString())).thenReturn(spec);
        when(spec.param(any())).thenReturn(spec);
        when(spec.params(any(), any())).thenReturn(spec);

        ResultSet rs = mock(ResultSet.class);
        when(rs.getLong("industry_id")).thenReturn(2L);
        when(rs.getString("code")).thenReturn("INDUSTRY_ADMIN");
        when(rs.getLong("id")).thenReturn(55L);
        when(rs.getString("token_type")).thenReturn("PARTICIPANT_QR");
        when(rs.getLong("session_id")).thenReturn(99L);
        when(rs.getObject("booking_id", Long.class)).thenReturn(41L);
        when(rs.getObject("student_user_id", Long.class)).thenReturn(10L);
        when(rs.getBoolean("revoked")).thenReturn(false);
        when(rs.getBoolean("expired")).thenReturn(false);

        when(spec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<Object> mapper = inv.getArgument(0);
            JdbcClient.MappedQuerySpec<Object> query = mock(JdbcClient.MappedQuerySpec.class);
            when(query.list()).thenAnswer(ignored -> List.of(mapper.mapRow(rs, 0)));
            when(query.optional()).thenAnswer(ignored -> Optional.ofNullable(mapper.mapRow(rs, 0)));
            when(query.single()).thenAnswer(ignored -> mapper.mapRow(rs, 0));
            return query;
        });

        JdbcClient.MappedQuerySpec<String> stringQuery = mock(JdbcClient.MappedQuerySpec.class);
        when(stringQuery.single()).thenReturn("OPEN");
        when(spec.query(String.class)).thenReturn(stringQuery);

        var service = new AttendanceService(jdbc, new AttendanceQrTokenService(new MockEnvironment()));

        // Wrong session on Industry verifyParticipantQr -> 409 CONFLICT
        assertStatus(HttpStatus.CONFLICT, () -> service.verifyParticipantQr(20L, 9L, "participant_token_1234", QrAction.CHECK_IN));

        // Finalized window blocks manual attendance changes -> 409 CONFLICT
        when(rs.getLong("participant_id")).thenReturn(101L);
        when(rs.getLong("booking_id")).thenReturn(41L);
        when(rs.getString("booking_reference")).thenReturn("EXP-1A2B3C");
        when(rs.getLong("college_id")).thenReturn(1L);
        when(rs.getLong("session_id")).thenReturn(9L);
        when(rs.getString("pricing_type")).thenReturn("FREE");
        when(rs.getString("booking_status")).thenReturn("CONFIRMED");
        when(rs.getString("payment_status")).thenReturn("NOT_REQUIRED");
        when(rs.getString("session_state")).thenReturn("OPEN");
        when(rs.getString("state")).thenReturn("OPEN");
        when(rs.getString("start_at_iso")).thenReturn(UTC.format(Instant.now().minusSeconds(1800)));
        when(rs.getString("end_at_iso")).thenReturn(UTC.format(Instant.now().plusSeconds(3600)));
        when(rs.getString("status")).thenReturn("FINALIZED");
        assertStatus(HttpStatus.CONFLICT,
                () -> service.markManualAttendance(20L, 101L, AttendanceStatus.VERIFIED, "Post-finalization attempt"));

        // Correction decision rejected when correction_status is null or already resolved
        when(rs.getString("status")).thenReturn("OPEN", "CHECKED_OUT", "OPEN", "CHECKED_OUT");
        when(rs.getString("correction_status")).thenReturn(null);
        assertStatus(HttpStatus.CONFLICT, () -> service.decideAttendanceCorrection(
                20L, 101L, AttendanceCorrectionStatus.APPROVED, "No pending correction"));
        when(rs.getString("correction_status")).thenReturn("APPROVED");
        assertStatus(HttpStatus.CONFLICT, () -> service.decideAttendanceCorrection(
                20L, 101L, AttendanceCorrectionStatus.REJECTED, "Already decided correction"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void enforcesSessionTimingWindowsAndBlocksPrematureOrUnresolvedBookingFinalization() throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec spec = mock(JdbcClient.StatementSpec.class);
        when(jdbc.sql(anyString())).thenReturn(spec);
        when(spec.param(any())).thenReturn(spec);
        when(spec.params(any(), any())).thenReturn(spec);
        when(spec.params(any(), any(), any())).thenReturn(spec);

        ResultSet rs = mock(ResultSet.class);
        when(rs.getLong("industry_id")).thenReturn(2L);
        when(rs.getString("code")).thenReturn("INDUSTRY_ADMIN");
        when(rs.getLong("id")).thenReturn(9L);
        when(rs.getString("state")).thenReturn("OPEN");
        when(rs.getString("start_at_iso")).thenReturn(UTC.format(Instant.now().plusSeconds(7200)));
        when(rs.getString("end_at_iso")).thenReturn(UTC.format(Instant.now().plusSeconds(14400)));
        when(rs.getString("booking_status")).thenReturn("APPROVED");

        when(spec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<Object> mapper = inv.getArgument(0);
            JdbcClient.MappedQuerySpec<Object> query = mock(JdbcClient.MappedQuerySpec.class);
            when(query.list()).thenAnswer(ignored -> List.of(mapper.mapRow(rs, 0)));
            when(query.optional()).thenAnswer(ignored -> Optional.ofNullable(mapper.mapRow(rs, 0)));
            return query;
        });

        var service = new AttendanceService(jdbc, new AttendanceQrTokenService(new MockEnvironment()));

        // Opening window more than 30m before session start -> 409 CONFLICT
        assertStatus(HttpStatus.CONFLICT, () -> service.openAttendanceWindow(20L, 9L));

        // Unresolved APPROVED booking blocks finalization -> 409 CONFLICT
        assertStatus(HttpStatus.CONFLICT, () -> service.finalizeSessionAttendance(20L, 9L));

        // Even with only CONFIRMED bookings, premature finalization before session endAt -> 409 CONFLICT
        when(rs.getString("booking_status")).thenReturn("CONFIRMED");
        assertStatus(HttpStatus.CONFLICT, () -> service.finalizeSessionAttendance(20L, 9L));
    }

    @Test
    @SuppressWarnings("unchecked")
    void participantQrGetStatusRemainsReadOnlyAndNeverReturnsRawTokens() throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec spec = mock(JdbcClient.StatementSpec.class);
        when(jdbc.sql(anyString())).thenReturn(spec);
        when(spec.param(any())).thenReturn(spec);
        when(spec.params(any(), any(), any())).thenReturn(spec);

        JdbcClient.MappedQuerySpec<Long> longQuery = mock(JdbcClient.MappedQuerySpec.class);
        when(longQuery.optional()).thenReturn(Optional.of(1L));
        when(spec.query(Long.class)).thenReturn(longQuery);

        ResultSet rs = mock(ResultSet.class);
        when(rs.getLong("participant_id")).thenReturn(101L);
        when(rs.getLong("booking_id")).thenReturn(41L);
        when(rs.getString("booking_reference")).thenReturn("EXP-1");
        when(rs.getLong("industry_id")).thenReturn(2L);
        when(rs.getLong("college_id")).thenReturn(1L);
        when(rs.getLong("session_id")).thenReturn(9L);
        when(rs.getString("pricing_type")).thenReturn("FREE");
        when(rs.getString("booking_status")).thenReturn("CONFIRMED");
        when(rs.getString("payment_status")).thenReturn("NOT_REQUIRED");
        when(rs.getString("session_state")).thenReturn("OPEN");
        when(rs.getString("status")).thenReturn("OPEN");
        when(rs.getString("issued_at")).thenReturn("2026-12-20T09:00:00Z");
        when(rs.getString("expires_at")).thenReturn("2026-12-20T09:05:00Z");

        when(spec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<Object> mapper = inv.getArgument(0);
            JdbcClient.MappedQuerySpec<Object> query = mock(JdbcClient.MappedQuerySpec.class);
            when(query.optional()).thenAnswer(ignored -> Optional.ofNullable(mapper.mapRow(rs, 0)));
            return query;
        });

        var service = new AttendanceService(jdbc, new AttendanceQrTokenService(new MockEnvironment()));
        AttendanceQrToken metadata = service.getStudentParticipantQrStatus(10L, 41L, 9L);
        assertThat(metadata.token()).isNull();
        assertThat(metadata.revoked()).isFalse();
        assertThat(metadata.windowStatus()).isEqualTo(AttendanceWindowStatus.OPEN);
        verify(spec, never()).update();
    }

    private static void assertStatus(HttpStatus status, org.assertj.core.api.ThrowableAssert.ThrowingCallable action) {
        assertThatThrownBy(action)
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(status);
    }
}
