package com.exposync.attendance;

import com.exposync.attendance.AttendanceModels.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@RestController
@Validated
@RequestMapping("/api/v1/student")
@Profile("mysql & !provision-admin")
public class StudentAttendanceController {
    private final AttendanceOperations attendance;

    public StudentAttendanceController(AttendanceOperations attendance) {
        this.attendance = attendance;
    }

    @GetMapping("/attendance")
    ResponseEntity<AttendancePage<StudentAttendanceRecord>> listAttendance(
            @RequestParam(defaultValue = "") @Size(max = 160) String search,
            @RequestParam(defaultValue = "") @Size(max = 32) String exposureType,
            @RequestParam(defaultValue = "") @Size(max = 24) String attendanceStatus,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(attendance.listStudentAttendance(actor(principal), new AttendanceFilters(
                        search, exposureType, attendanceStatus, null, null, null, page, size)));
    }

    @GetMapping("/attendance/{participantId}")
    ResponseEntity<StudentAttendanceRecord> getAttendance(
            @PathVariable @Positive long participantId,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(attendance.getStudentAttendance(actor(principal), participantId));
    }

    @GetMapping("/bookings/{bookingId}/attendance/qr")
    ResponseEntity<AttendanceQrToken> getParticipantQrStatus(
            @PathVariable @Positive long bookingId,
            @RequestParam @Positive long sessionId,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(attendance.getStudentParticipantQrStatus(actor(principal), bookingId, sessionId));
    }

    @PostMapping("/bookings/{bookingId}/attendance/qr")
    ResponseEntity<AttendanceQrToken> issueParticipantQr(
            @PathVariable @Positive long bookingId,
            @RequestParam(required = false) @Positive Long sessionId,
            @Valid @RequestBody(required = false) RefreshQrRequest body,
            JwtAuthenticationToken principal) {
        Long resolvedSession = sessionId != null ? sessionId : (body == null ? null : body.sessionId());
        if (resolvedSession == null || resolvedSession <= 0) {
            return ResponseEntity.badRequest().build();
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(attendance.issueStudentParticipantQr(actor(principal), bookingId, resolvedSession, false));
    }

    @PostMapping("/bookings/{bookingId}/attendance/qr/refresh")
    ResponseEntity<AttendanceQrToken> refreshParticipantQr(
            @PathVariable @Positive long bookingId,
            @RequestParam(required = false) @Positive Long sessionId,
            @Valid @RequestBody(required = false) RefreshQrRequest body,
            JwtAuthenticationToken principal) {
        Long resolvedSession = sessionId != null ? sessionId : (body == null ? null : body.sessionId());
        if (resolvedSession == null || resolvedSession <= 0) {
            return ResponseEntity.badRequest().build();
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(attendance.issueStudentParticipantQr(actor(principal), bookingId, resolvedSession, true));
    }

    @PostMapping("/attendance/qr-submit")
    ResponseEntity<QrVerificationResult> submitQr(
            @Valid @RequestBody QrSubmitRequest body,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(attendance.submitStudentSessionQr(actor(principal), body.token(), body.action()));
    }

    private static long actor(JwtAuthenticationToken principal) {
        return Long.parseLong(principal.getName());
    }

    public record QrSubmitRequest(
            @NotBlank @Size(min = 8, max = 512) String token,
            QrAction action) {}

    public record RefreshQrRequest(@NotNull @Positive Long sessionId) {}
}
