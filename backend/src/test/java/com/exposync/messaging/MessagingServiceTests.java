package com.exposync.messaging;

import com.exposync.messaging.MessagingModels.*;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.server.ResponseStatusException;

import java.sql.ResultSet;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class MessagingServiceTests {

    @Test
    @SuppressWarnings("unchecked")
    void enforcesCollegeMediatedRulesAndRejectsStudentOpportunityOrUnconfirmedIndustryChat() throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec spec = mock(JdbcClient.StatementSpec.class);
        when(jdbc.sql(anyString())).thenReturn(spec);
        when(spec.param(any())).thenReturn(spec);
        when(spec.params(any(Object[].class))).thenReturn(spec);

        ResultSet rs = mock(ResultSet.class);
        when(rs.getString("code")).thenReturn("STUDENT");
        when(rs.getLong("organization_id")).thenReturn(1L);
        when(rs.getString("display_name")).thenReturn("Aarav Student");
        when(rs.getObject("coord_dept_id", Long.class)).thenReturn(null);

        when(spec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<Object> mapper = inv.getArgument(0);
            JdbcClient.MappedQuerySpec<Object> query = mock(JdbcClient.MappedQuerySpec.class);
            when(query.list()).thenAnswer(ignored -> List.of(mapper.mapRow(rs, 0)));
            return query;
        });

        MessagingService service = new MessagingService(jdbc);

        // Student cannot start cold OPPORTUNITY conversation with any industry
        assertStatus(HttpStatus.FORBIDDEN, () -> service.createConversation("student", 10L,
                new CreateConversationCommand(99L, ConversationContextType.OPPORTUNITY, 5L,
                        "Hello Industry", "Can I join your plant?", null)));

        // Self-messaging rejected with 400
        assertStatus(HttpStatus.BAD_REQUEST, () -> service.createConversation("student", 10L,
                new CreateConversationCommand(10L, ConversationContextType.BOOKING, 5L,
                        "Self chat", "Testing", null)));
    }

    @Test
    @SuppressWarnings("unchecked")
    void blocksCrossPortalMismatchesAndReturnsNotFoundForForeignConversationId() throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec spec = mock(JdbcClient.StatementSpec.class);
        when(jdbc.sql(anyString())).thenReturn(spec);
        when(spec.param(any())).thenReturn(spec);
        when(spec.params(any(), any())).thenReturn(spec);

        ResultSet rs = mock(ResultSet.class);
        when(rs.getString("code")).thenReturn("COLLEGE_ADMIN");
        when(rs.getLong("organization_id")).thenReturn(1L);
        when(rs.getString("display_name")).thenReturn("College Admin");
        when(rs.getObject("coord_dept_id", Long.class)).thenReturn(null);

        when(spec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<Object> mapper = inv.getArgument(0);
            JdbcClient.MappedQuerySpec<Object> query = mock(JdbcClient.MappedQuerySpec.class);
            when(query.list()).thenAnswer(ignored -> List.of(mapper.mapRow(rs, 0)));
            when(query.optional()).thenReturn(Optional.empty());
            return query;
        });

        MessagingService service = new MessagingService(jdbc);

        // College role hitting industry portal -> 403
        assertStatus(HttpStatus.FORBIDDEN, () -> service.getUnreadSummary("industry", 10L));
        // Non-member accessing guessed conversation ID -> 404
        assertStatus(HttpStatus.NOT_FOUND, () -> service.getConversation(10L, 999L));
        assertStatus(HttpStatus.NOT_FOUND, () -> service.sendMessage(10L, 999L, "Hi", null));
    }

    @Test
    @SuppressWarnings("unchecked")
    void rejectsClientRequestIdReuseWithDifferentBodyContent() throws Exception {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec spec = mock(JdbcClient.StatementSpec.class);
        when(jdbc.sql(anyString())).thenReturn(spec);
        when(spec.param(any())).thenReturn(spec);
        when(spec.params(any(), any())).thenReturn(spec);
        when(spec.params(any(), any(), any())).thenReturn(spec);

        ResultSet actorRs = mock(ResultSet.class);
        when(actorRs.getString("code")).thenReturn("COLLEGE_ADMIN");
        when(actorRs.getLong("organization_id")).thenReturn(1L);
        when(actorRs.getString("display_name")).thenReturn("College Admin");
        when(actorRs.getObject("coord_dept_id", Long.class)).thenReturn(null);

        ResultSet convRs = mock(ResultSet.class);
        when(convRs.getLong("id")).thenReturn(5L);
        when(convRs.getString("subject")).thenReturn("Subject");
        when(convRs.getString("context_type")).thenReturn("BOOKING");
        when(convRs.getLong("context_id")).thenReturn(12L);
        when(convRs.getString("context_reference")).thenReturn("EXP-BK-12");
        when(convRs.getString("context_title")).thenReturn("CNC");
        when(convRs.getObject("college_id", Long.class)).thenReturn(1L);
        when(convRs.getObject("department_id", Long.class)).thenReturn(10L);
        when(convRs.getObject("industry_id", Long.class)).thenReturn(3L);
        when(convRs.getObject("session_id", Long.class)).thenReturn(7L);

        ResultSet msgRs = mock(ResultSet.class);
        when(msgRs.getLong("id")).thenReturn(50L);
        when(msgRs.getLong("conversation_id")).thenReturn(5L);
        when(msgRs.getLong("sender_user_id")).thenReturn(10L);
        when(msgRs.getString("sender_name")).thenReturn("College Admin");
        when(msgRs.getString("sender_role_code")).thenReturn("COLLEGE_ADMIN");
        when(msgRs.getString("body")).thenReturn("Original message body.");
        when(msgRs.getString("sent_at")).thenReturn("2026-12-11T15:00:00Z");
        when(msgRs.getString("read_at")).thenReturn(null);

        JdbcClient.MappedQuerySpec<Long> longQuery = mock(JdbcClient.MappedQuerySpec.class);
        when(spec.query(Long.class)).thenReturn(longQuery);
        when(longQuery.single()).thenReturn(1L);

        when(spec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<Object> mapper = inv.getArgument(0);
            JdbcClient.MappedQuerySpec<Object> query = mock(JdbcClient.MappedQuerySpec.class);
            when(query.list()).thenAnswer(ignored -> List.of(mapper.mapRow(actorRs, 0)));
            when(query.optional()).thenAnswer(ignored -> {
                try {
                    return Optional.ofNullable(mapper.mapRow(msgRs, 0));
                } catch (Exception ex) {
                    return Optional.ofNullable(mapper.mapRow(convRs, 0));
                }
            });
            return query;
        });

        // Distinguish ConversationRow vs ConversationMessage by using sequential SQL stubbing cleanly via separate query count:
        java.util.concurrent.atomic.AtomicInteger optCall = new java.util.concurrent.atomic.AtomicInteger();
        when(spec.query(any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<Object> mapper = inv.getArgument(0);
            JdbcClient.MappedQuerySpec<Object> query = mock(JdbcClient.MappedQuerySpec.class);
            when(query.list()).thenAnswer(ignored -> List.of(mapper.mapRow(actorRs, 0)));
            when(query.optional()).thenAnswer(ignored -> optCall.getAndIncrement() == 0
                    ? Optional.ofNullable(mapper.mapRow(convRs, 0))
                    : Optional.ofNullable(mapper.mapRow(msgRs, 0)));
            return query;
        });

        MessagingService service = new MessagingService(jdbc);
        assertStatus(HttpStatus.CONFLICT, () -> service.sendMessage(10L, 5L, "Altered message body!", "req-1"));
    }

    private static void assertStatus(HttpStatus status, org.assertj.core.api.ThrowableAssert.ThrowingCallable action) {
        assertThatThrownBy(action)
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(status);
    }
}
