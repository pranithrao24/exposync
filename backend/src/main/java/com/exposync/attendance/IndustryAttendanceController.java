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
@RequestMapping("/api/v1/industry")
@Profile("mysql & !provision-admin")
public class IndustryAttendanceController {
    private final AttendanceOperations attendance;

    public IndustryAttendanceController(AttendanceOperations attendance) {
        this.attendance = attendance;
    }

    @PostMapping("/sessions/{sessionId}/attendance/window/open")
    ResponseEntity<AttendanceWindow> openWindow(
            @PathVariable @Positive long sessionId,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(attendance.openAttendanceWindow(actor(principal), sessionId));
    }

    @PostMapping("/sessions/{sessionId}/attendance/window/close")
    ResponseEntity<AttendanceWindow> closeWindow(
            @PathVariable @Positive long sessionId,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(attendance.closeAttendanceWindow(actor(principal), sessionId));
    }

    @PostMapping("/sessions/{sessionId}/attendance/finalize")
    ResponseEntity<AttendanceWindow> finalizeAttendance(
            @PathVariable @Positive long sessionId,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(attendance.finalizeSessionAttendance(actor(principal), sessionId));
    }

    @PostMapping("/sessions/{sessionId}/attendance/qr")
    ResponseEntity<AttendanceQrToken> generateSessionQr(
            @PathVariable @Positive long sessionId,
            JwtAuthenticationToken principal) {
        return ResponseEntity.status(201).cacheControl(CacheControl.noStore())
                .body(attendance.issueSessionQr(actor(principal), sessionId, false));
    }

    @PostMapping("/sessions/{sessionId}/attendance/qr/regenerate")
    ResponseEntity<AttendanceQrToken> regenerateSessionQr(
            @PathVariable @Positive long sessionId,
            JwtAuthenticationToken principal) {
        return ResponseEntity.status(201).cacheControl(CacheControl.noStore())
                .body(attendance.issueSessionQr(actor(principal), sessionId, true));
    }

    @PostMapping("/sessions/{sessionId}/attendance/qr/revoke")
    ResponseEntity<AttendanceQrToken> revokeSessionQr(
            @PathVariable @Positive long sessionId,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(attendance.revokeSessionQr(actor(principal), sessionId));
    }

    @GetMapping("/attendance/roster")
    ResponseEntity<IndustryRosterResponse> listRoster(
            @RequestParam(required = false) @Positive Long sessionId,
            @RequestParam(defaultValue = "") @Size(max = 160) String search,
            @RequestParam(defaultValue = "") @Size(max = 32) String exposureType,
            @RequestParam(defaultValue = "") @Size(max = 24) String attendanceStatus,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(attendance.listIndustrySessionRoster(actor(principal), sessionId, new AttendanceFilters(
                        search, exposureType, attendanceStatus, null, null, sessionId, page, size)));
    }

    @GetMapping("/sessions/{sessionId}/attendance")
    ResponseEntity<IndustryRosterResponse> listSessionAttendance(
            @PathVariable @Positive long sessionId,
            @RequestParam(defaultValue = "") @Size(max = 160) String search,
            @RequestParam(defaultValue = "") @Size(max = 32) String exposureType,
            @RequestParam(defaultValue = "") @Size(max = 24) String attendanceStatus,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(attendance.listIndustrySessionRoster(actor(principal), sessionId, new AttendanceFilters(
                        search, exposureType, attendanceStatus, null, null, sessionId, page, size)));
    }

    @PostMapping("/sessions/{sessionId}/attendance/verify-qr")
    ResponseEntity<QrVerificationResult> verifyParticipantQr(
            @PathVariable @Positive long sessionId,
            @Valid @RequestBody VerifyQrRequest body,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(attendance.verifyParticipantQr(actor(principal), sessionId, body.token(), body.action()));
    }

    @PostMapping("/attendance/{participantId}/manual")
    ResponseEntity<IndustryAttendanceRosterItem> markManual(
            @PathVariable @Positive long participantId,
            @Valid @RequestBody ManualAttendanceRequest body,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(attendance.markManualAttendance(actor(principal), participantId, body.targetStatus(), body.reason()));
    }

    @PostMapping("/attendance/{participantId}/correction-decision")
    ResponseEntity<IndustryAttendanceRosterItem> decideCorrection(
            @PathVariable @Positive long participantId,
            @Valid @RequestBody CorrectionDecisionRequest body,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(attendance.decideAttendanceCorrection(actor(principal), participantId, body.decision(), body.reason()));
    }

    private static long actor(JwtAuthenticationToken principal) {
        return Long.parseLong(principal.getName());
    }

    public record VerifyQrRequest(
            @NotBlank @Size(min = 8, max = 512) String token,
            @NotNull QrAction action) {}

    public record ManualAttendanceRequest(
            @NotNull AttendanceStatus targetStatus,
            @NotBlank @Size(min = 5, max = 500) String reason) {}

    public record CorrectionDecisionRequest(
            @NotNull AttendanceCorrectionStatus decision,
            @NotBlank @Size(min = 5, max = 500) String reason) {}
}
