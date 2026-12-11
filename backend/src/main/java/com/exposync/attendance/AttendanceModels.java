package com.exposync.attendance;

import com.exposync.booking.BookingModels.BookingStatus;
import com.exposync.booking.BookingModels.PaymentStatus;
import com.exposync.opportunity.OpportunityModels.ExposureType;

import java.util.List;

public final class AttendanceModels {
    private AttendanceModels() {}

    public enum AttendanceStatus {
        EXPECTED, CHECKED_IN, CHECKED_OUT, VERIFIED, ABSENT
    }

    public enum AttendanceMethod {
        SESSION_QR, PARTICIPANT_QR, MANUAL
    }

    public enum AttendanceCorrectionStatus {
        REQUESTED, APPROVED, REJECTED
    }

    public enum AttendanceWindowStatus {
        NOT_OPENED, OPEN, CLOSED, FINALIZED
    }

    public enum QrAction {
        CHECK_IN, CHECK_OUT
    }

    public record AttendanceQrToken(
            String token,
            String qrImageDataUrl,
            AttendanceMethod method,
            Long bookingId,
            long sessionId,
            String issuedAt,
            String expiresAt,
            boolean revoked,
            AttendanceWindowStatus windowStatus) {}

    public record AttendanceAuditEntry(
            long id,
            String eventType,
            AttendanceStatus previousStatus,
            AttendanceStatus newStatus,
            AttendanceMethod methodUsed,
            String actorName,
            String reason,
            String occurredAt) {}

    public record StudentAttendanceRecord(
            long id,
            long bookingId,
            String bookingReference,
            long opportunityId,
            String opportunityTitle,
            ExposureType exposureType,
            long industryId,
            String industryName,
            long sessionId,
            String sessionTitle,
            String sessionStartAt,
            String sessionEndAt,
            String location,
            BookingStatus bookingStatus,
            PaymentStatus paymentStatus,
            boolean eligibleForAttendance,
            String ineligibilityReason,
            AttendanceStatus attendanceStatus,
            AttendanceMethod methodUsed,
            String checkInAt,
            String checkOutAt,
            String verifiedAt,
            boolean qrTokenAvailable,
            AttendanceWindowStatus windowStatus,
            List<AttendanceAuditEntry> auditHistory) {}

    public record IndustryAttendanceRosterItem(
            long id,
            long bookingId,
            String bookingReference,
            long studentUserId,
            String studentName,
            String studentEmail,
            String rollNumber,
            String collegeName,
            String departmentName,
            long opportunityId,
            String opportunityTitle,
            ExposureType exposureType,
            long sessionId,
            AttendanceStatus attendanceStatus,
            AttendanceMethod methodUsed,
            String checkInAt,
            String checkOutAt,
            String verifiedAt,
            AttendanceCorrectionStatus correctionStatus,
            String correctionReason,
            List<AttendanceAuditEntry> auditHistory) {}

    public record CollegeAttendanceRecord(
            long id,
            long studentUserId,
            String studentName,
            String studentEmail,
            String rollNumber,
            Long departmentId,
            String departmentName,
            long bookingId,
            String bookingReference,
            long opportunityId,
            String opportunityTitle,
            ExposureType exposureType,
            long industryId,
            String industryName,
            long sessionId,
            String sessionTitle,
            String sessionStartAt,
            String sessionEndAt,
            AttendanceStatus attendanceStatus,
            AttendanceMethod methodUsed,
            String checkInAt,
            String checkOutAt,
            String verifiedAt) {}

    public record SessionAttendanceSummary(
            long totalRegistered,
            long presentCount,
            long absentCount,
            long pendingCheckIns,
            long completedCount,
            double attendancePercentage,
            AttendanceWindowStatus windowStatus) {}

    public record AttendanceWindow(
            Long id,
            long sessionId,
            long opportunityId,
            String opportunityTitle,
            AttendanceWindowStatus status,
            String openedAt,
            String closedAt,
            String finalizedAt,
            SessionAttendanceSummary summary) {}

    public record AttendancePage<T>(
            List<T> items,
            long total,
            int page,
            int size) {}

    public record IndustryRosterResponse(
            SessionAttendanceSummary summary,
            AttendancePage<IndustryAttendanceRosterItem> roster) {}

    public record CollegeAttendanceResponse(
            SessionAttendanceSummary summary,
            AttendancePage<CollegeAttendanceRecord> records) {}

    public record QrVerificationResult(
            boolean verified,
            String code,
            String participantName,
            String bookingReference,
            AttendanceStatus attendanceStatus,
            String occurredAt,
            String message) {}

    public record AttendanceFilters(
            String search,
            String exposureType,
            String attendanceStatus,
            Long departmentId,
            Long opportunityId,
            Long sessionId,
            int page,
            int size) {}
}
