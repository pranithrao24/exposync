package com.exposync.attendance;

import com.exposync.attendance.AttendanceModels.*;

public interface AttendanceOperations {
    // Student endpoints
    AttendancePage<StudentAttendanceRecord> listStudentAttendance(long actorId, AttendanceFilters filters);

    StudentAttendanceRecord getStudentAttendance(long actorId, long participantId);

    AttendanceQrToken getStudentParticipantQrStatus(long actorId, long bookingId, long sessionId);

    AttendanceQrToken issueStudentParticipantQr(long actorId, long bookingId, long sessionId, boolean refresh);

    QrVerificationResult submitStudentSessionQr(long actorId, String rawToken, QrAction action);

    // College monitoring endpoints (read-only)
    CollegeAttendanceResponse listCollegeAttendance(long actorId, AttendanceFilters filters);

    CollegeAttendanceResponse listCollegeBookingAttendance(long actorId, long bookingId, AttendanceFilters filters);

    // Industry window, QR, roster, manual marking & finalization endpoints
    AttendanceWindow openAttendanceWindow(long actorId, long sessionId);

    AttendanceWindow closeAttendanceWindow(long actorId, long sessionId);

    AttendanceWindow finalizeSessionAttendance(long actorId, long sessionId);

    AttendanceQrToken issueSessionQr(long actorId, long sessionId, boolean regenerate);

    AttendanceQrToken revokeSessionQr(long actorId, long sessionId);

    IndustryRosterResponse listIndustrySessionRoster(long actorId, Long sessionId, AttendanceFilters filters);

    QrVerificationResult verifyParticipantQr(long actorId, long sessionId, String rawToken, QrAction action);

    IndustryAttendanceRosterItem markManualAttendance(
            long actorId, long rosterParticipantId, AttendanceStatus targetStatus, String reason);

    IndustryAttendanceRosterItem decideAttendanceCorrection(
            long actorId, long rosterParticipantId, AttendanceCorrectionStatus decision, String reason);
}
