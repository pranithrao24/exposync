package com.exposync.assessment;

import com.exposync.attendance.AttendanceModels.AttendanceStatus;
import com.exposync.attendance.AttendanceModels.AttendanceWindowStatus;
import com.exposync.booking.BookingModels.BookingStatus;
import com.exposync.booking.BookingModels.PaymentStatus;
import com.exposync.opportunity.OpportunityModels.ExposureType;

import java.math.BigDecimal;
import java.util.List;

public final class AssessmentModels {
    private AssessmentModels() {}

    public enum AssessmentStatus {
        DRAFT, SUBMITTED, COLLEGE_REVIEW, APPROVED, RETURNED, REJECTED, PUBLISHED
    }

    public enum AssessmentReviewDecision {
        APPROVED, RETURNED, REJECTED
    }

    public enum AssessmentCriterionCode {
        TECHNICAL_UNDERSTANDING("Technical Understanding"),
        PRACTICAL_PERFORMANCE("Practical Performance"),
        PROFESSIONAL_BEHAVIOUR("Professional Behaviour"),
        COMMUNICATION("Communication"),
        SAFETY_AWARENESS("Safety Awareness"),
        PARTICIPATION_ENGAGEMENT("Participation and Engagement");

        private final String label;

        AssessmentCriterionCode(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public record CriterionInput(
            AssessmentCriterionCode criterionCode,
            Integer score,
            String comment) {}

    public record SkillRatingInput(
            String skillCode,
            String skillName,
            String category,
            Integer rating,
            String comment) {}

    public record CriterionScoreView(
            AssessmentCriterionCode criterionCode,
            String criterionLabel,
            int score,
            int maxScore,
            String comment) {}

    public record SkillRatingView(
            long id,
            long skillId,
            String skillCode,
            String skillName,
            String category,
            int rating,
            String comment) {}

    public record CollegeReviewView(
            long id,
            AssessmentReviewDecision decision,
            String rationale,
            String reviewerName,
            String reviewedAt) {}

    public record AssessmentAuditView(
            long id,
            String eventType,
            AssessmentStatus previousStatus,
            AssessmentStatus newStatus,
            String actorName,
            String details,
            String occurredAt) {}

    public record MentorAssignmentView(
            long id,
            long sessionId,
            long opportunityId,
            long mentorUserId,
            String mentorName,
            String mentorEmail,
            boolean active,
            String assignedAt) {}

    public record AssessmentCandidate(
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
            long collegeId,
            String collegeName,
            String departmentName,
            long studentUserId,
            String studentName,
            String studentEmail,
            String rollNumber,
            BookingStatus bookingStatus,
            PaymentStatus paymentStatus,
            AttendanceStatus attendanceStatus,
            AttendanceWindowStatus attendanceWindowStatus,
            boolean eligibleForDraft,
            boolean eligibleForPublish,
            String ineligibilityReason,
            Long currentAssessmentId,
            Integer currentAssessmentVersion,
            AssessmentStatus currentAssessmentStatus) {}

    public record IndustryAssessmentDetail(
            long id,
            int version,
            boolean currentVersion,
            Long previousVersionId,
            long bookingParticipantId,
            long bookingId,
            String bookingReference,
            long opportunityId,
            String opportunityTitle,
            ExposureType exposureType,
            long sessionId,
            String sessionTitle,
            long industryId,
            String industryName,
            long collegeId,
            String collegeName,
            Long departmentId,
            String departmentName,
            long studentUserId,
            String studentName,
            String studentEmail,
            String rollNumber,
            long evaluatorUserId,
            String evaluatorName,
            AssessmentStatus status,
            boolean resultsPublished,
            Integer totalScore,
            int maxTotalScore,
            BigDecimal overallScore,
            BigDecimal overallPercentage,
            String grade,
            String mentorFeedback,
            String improvementRecommendations,
            String internalNotes,
            AttendanceStatus attendanceStatus,
            AttendanceWindowStatus attendanceWindowStatus,
            String submittedAt,
            String finalizedAt,
            String createdAt,
            String updatedAt,
            List<CriterionScoreView> criterionScores,
            List<SkillRatingView> skillRatings,
            CollegeReviewView collegeReview,
            List<AssessmentAuditView> auditHistory) {}

    public record IndustryAssessmentItem(
            long id,
            int version,
            long bookingParticipantId,
            long bookingId,
            String bookingReference,
            long opportunityId,
            String opportunityTitle,
            ExposureType exposureType,
            long sessionId,
            String sessionTitle,
            long collegeId,
            String collegeName,
            String departmentName,
            long studentUserId,
            String studentName,
            String studentEmail,
            String rollNumber,
            String evaluatorName,
            AssessmentStatus status,
            boolean resultsPublished,
            Integer totalScore,
            int maxTotalScore,
            BigDecimal overallScore,
            BigDecimal overallPercentage,
            String grade,
            String submittedAt,
            String finalizedAt,
            String updatedAt) {}

    public record SessionAssessmentSummary(
            long sessionId,
            long eligibleVerifiedCount,
            long draftedCount,
            long submittedCount,
            long collegeReviewCount,
            long approvedCount,
            long returnedCount,
            long rejectedCount,
            long publishedCount,
            BigDecimal averagePublishedScore) {}

    public record CollegeAssessmentRecord(
            long id,
            int version,
            long bookingParticipantId,
            long bookingId,
            String bookingReference,
            long opportunityId,
            String opportunityTitle,
            ExposureType exposureType,
            long sessionId,
            String sessionTitle,
            long industryId,
            String industryName,
            Long departmentId,
            String departmentName,
            long studentUserId,
            String studentName,
            String studentEmail,
            String rollNumber,
            String evaluatorName,
            AssessmentStatus status,
            boolean resultsPublished,
            Integer totalScore,
            int maxTotalScore,
            BigDecimal overallScore,
            BigDecimal overallPercentage,
            String grade,
            String mentorFeedback,
            String improvementRecommendations,
            String submittedAt,
            String finalizedAt,
            List<CriterionScoreView> criterionScores,
            List<SkillRatingView> skillRatings,
            CollegeReviewView collegeReview) {}

    public record CollegeAssessmentSummary(
            long totalAssessments,
            long awaitingReviewCount,
            long approvedCount,
            long returnedCount,
            long rejectedCount,
            long publishedCount) {}

    public record CollegeAssessmentResponse(
            CollegeAssessmentSummary summary,
            AssessmentPage<CollegeAssessmentRecord> records) {}

    public record StudentAssessmentResult(
            long id,
            int version,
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
            String evaluatorName,
            AssessmentStatus status,
            boolean resultsPublished,
            Integer totalScore,
            int maxTotalScore,
            BigDecimal overallScore,
            BigDecimal overallPercentage,
            String grade,
            String mentorFeedback,
            String improvementRecommendations,
            AttendanceStatus attendanceStatus,
            AttendanceWindowStatus attendanceWindowStatus,
            boolean eligibleForCredentialEvidence,
            String finalizedAt,
            List<CriterionScoreView> criterionScores,
            List<SkillRatingView> skillRatings) {}

    public record StudentVerifiedSkill(
            long assessmentId,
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

    public record AssessmentFilters(
            String search,
            String exposureType,
            String status,
            Long sessionId,
            Long opportunityId,
            Long departmentId,
            Boolean eligibleOnly,
            int page,
            int size) {}

    public record AssessmentPage<T>(
            List<T> items,
            long total,
            int page,
            int size) {}
}
