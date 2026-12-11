package com.exposync.passport;

import com.exposync.attendance.AttendanceModels.AttendanceStatus;
import com.exposync.attendance.AttendanceModels.AttendanceWindowStatus;
import com.exposync.booking.BookingModels.BookingStatus;
import com.exposync.booking.BookingModels.PaymentStatus;
import com.exposync.certificate.CertificateModels.CertificateStatus;
import com.exposync.opportunity.OpportunityModels.ExposureType;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

public final class PassportModels {
    private PassportModels() {}

    public record PassportStudentIdentity(
            long studentUserId,
            String studentName,
            String studentEmail,
            long collegeId,
            String collegeName,
            Long departmentId,
            String departmentName,
            String rollNumber,
            boolean publicRecipientNameConsent) {}

    public record PassportSummaryMetrics(
            long totalVerifiedExposures,
            long industriesEngaged,
            long totalVerifiedMinutes,
            BigDecimal totalVerifiedHours,
            long totalScheduledMinutes,
            BigDecimal totalScheduledHours,
            long verifiedSkillsCount,
            long issuedValidCertificatesCount,
            Map<ExposureType, Long> exposureTypeBreakdown) {}

    public record PassportSkillItem(
            long skillId,
            String skillCode,
            String skillName,
            String category,
            int rating,
            String comment,
            long opportunityId,
            String opportunityTitle,
            ExposureType exposureType,
            String industryName,
            String verifiedAt) {}

    public record PassportExposureEntry(
            long bookingParticipantId,
            long bookingId,
            String bookingReference,
            long opportunityId,
            String opportunityTitle,
            ExposureType exposureType,
            long sessionId,
            String sessionTitle,
            String sessionStartAt,
            String sessionEndAt,
            long industryId,
            String industryName,
            long collegeId,
            String collegeName,
            Long departmentId,
            String departmentName,
            String studentName,
            String rollNumber,
            BookingStatus bookingStatus,
            PaymentStatus paymentStatus,
            AttendanceStatus attendanceStatus,
            AttendanceWindowStatus attendanceWindowStatus,
            int scheduledDurationMinutes,
            Integer verifiedDurationMinutes,
            long assessmentId,
            int assessmentVersion,
            BigDecimal overallScore,
            BigDecimal overallPercentage,
            String grade,
            String mentorFeedback,
            List<PassportSkillItem> skills,
            Long certificateId,
            String certificateSerialNumber,
            CertificateStatus certificateStatus,
            boolean credentialEligible,
            String verifiedAt) {}

    public record StudentPassportResponse(
            PassportStudentIdentity student,
            PassportSummaryMetrics summary,
            PassportPage<PassportExposureEntry> exposures,
            List<PassportSkillItem> skills,
            String lastUpdatedAt) {}

    public record CollegeCredentialSummary(
            long verifiedExposuresCount,
            long uniqueStudentsCount,
            long issuedValidCertificatesCount,
            long revokedCertificatesCount) {}

    public record CollegeCredentialOverviewResponse(
            CollegeCredentialSummary summary,
            PassportPage<PassportExposureEntry> exposures) {}

    public record PassportFilters(
            String search,
            String exposureType,
            String industryName,
            Long departmentId,
            Long opportunityId,
            Long sessionId,
            String dateFrom,
            String dateTo,
            int page,
            int size) {}

    public record PassportPage<T>(
            List<T> items,
            long totalElements,
            int page,
            int size,
            int totalPages) {}
}
