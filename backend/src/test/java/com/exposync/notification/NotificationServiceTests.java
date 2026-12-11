package com.exposync.notification;

import com.exposync.notification.NotificationModels.*;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class NotificationServiceTests {

    @Test
    @SuppressWarnings("unchecked")
    void ignoresBlankEventsDeduplicatesRecipientsAndRejectsForeignNotifications() {
        JdbcClient jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec spec = mock(JdbcClient.StatementSpec.class);
        when(jdbc.sql(anyString())).thenReturn(spec);
        when(spec.param(any())).thenReturn(spec);
        when(spec.params(any(Object[].class))).thenReturn(spec);
        when(spec.update()).thenReturn(1);

        JdbcClient.MappedQuerySpec<Long> longQuery = mock(JdbcClient.MappedQuerySpec.class);
        when(spec.query(Long.class)).thenReturn(longQuery);
        when(longQuery.single()).thenReturn(1L);
        when(longQuery.optional()).thenReturn(Optional.empty());

        NotificationService service = new NotificationService(jdbc);

        // Blank key / invalid recipient skipped safely
        service.emit(0L, "ev-1", NotificationType.ATTENDANCE, "Title", "Desc", null, null);
        service.emit(5L, "   ", NotificationType.ATTENDANCE, "Title", "Desc", null, null);
        verify(spec, never()).update();

        // Duplicate recipient IDs deduplicated in emitToUsers using INSERT IGNORE
        service.emitToUsers(List.of(10L, 10L, 11L), "bk-conf-1", NotificationType.BOOKING_CONFIRMATION,
                "Booking confirmed", "Booking is confirmed.", "/student/bookings", "Open");
        verify(spec, times(2)).update();

        // Foreign notification markRead -> 404 NOT_FOUND
        assertThatThrownBy(() -> service.markRead(10L, 999L))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);

        // Inactive recipient blocked with 403 FORBIDDEN
        when(longQuery.single()).thenReturn(0L);
        assertThatThrownBy(() -> service.getSummary(10L))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);

        // Unsupported type filter -> 400 BAD_REQUEST
        when(longQuery.single()).thenReturn(1L);
        assertThatThrownBy(() -> service.listNotifications(10L, new NotificationFilterParams("INVALID_TYPE", false, 0, 10)))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    @SuppressWarnings("unchecked")
    void skipsWritesOnlyOnPreV14SchemaAndPropagatesPostV14DatabaseFailures() {
        JdbcClient preV14Jdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec preSpec = mock(JdbcClient.StatementSpec.class);
        when(preV14Jdbc.sql(anyString())).thenReturn(preSpec);
        JdbcClient.MappedQuerySpec<Long> preQuery = mock(JdbcClient.MappedQuerySpec.class);
        when(preSpec.query(Long.class)).thenReturn(preQuery);
        when(preQuery.single()).thenReturn(0L); // notifications table absent in V13

        NotificationService preService = new NotificationService(preV14Jdbc);
        preService.emit(10L, "ev-pre", NotificationType.BOOKING_CONFIRMATION, "Title", "Desc", null, null);
        verify(preSpec, never()).update();

        JdbcClient brokenJdbc = mock(JdbcClient.class);
        JdbcClient.StatementSpec brokenSpec = mock(JdbcClient.StatementSpec.class);
        when(brokenJdbc.sql(anyString())).thenReturn(brokenSpec);
        when(brokenSpec.params(any(Object[].class))).thenReturn(brokenSpec);
        JdbcClient.MappedQuerySpec<Long> postQuery = mock(JdbcClient.MappedQuerySpec.class);
        when(brokenSpec.query(Long.class)).thenReturn(postQuery);
        when(postQuery.single()).thenReturn(1L); // notifications table exists in V14
        when(brokenSpec.update()).thenThrow(new DataIntegrityViolationException("FK failure"));

        NotificationService brokenService = new NotificationService(brokenJdbc);
        assertThatThrownBy(() -> brokenService.emit(
                99999L, "ev-fk", NotificationType.BOOKING_CONFIRMATION, "Title", "Desc", null, null))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
