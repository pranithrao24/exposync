package com.exposync.project;

import com.exposync.opportunity.OpportunityModels.ExposureType;

import java.util.List;

public final class ProjectModels {
    private ProjectModels() {}

    public enum ProjectMode {
        INDIVIDUAL, TEAM
    }

    public enum ProjectStatus {
        DRAFT, ACTIVE, IN_REVIEW, REVISION_REQUESTED, COMPLETED, ARCHIVED, CANCELLED
    }

    public enum MilestoneStatus {
        PENDING, SUBMITTED, REVISION_REQUESTED, APPROVED
    }

    public enum SubmissionStatus {
        DRAFT, SUBMITTED, UNDER_REVIEW, REVISION_REQUESTED, APPROVED
    }

    public enum SubmissionDecision {
        APPROVE, REQUEST_REVISION
    }

    public enum ProjectParticipationStatus {
        SUBMITTED, NOMINATED, APPROVED, REJECTED, WITHDRAWN
    }

    public enum ProjectParticipantStatus {
        ACTIVE, REMOVED, COMPLETED
    }

    public record ProjectMilestone(
            long id,
            int sequenceNo,
            String title,
            String description,
            String dueDate,
            MilestoneStatus status) {}

    public record ProjectFeedback(
            long id,
            String authorName,
            String authorRole,
            String comment,
            boolean revisionRequested,
            String createdAt) {}

    public record ProjectSubmission(
            long id,
            long projectId,
            Long milestoneId,
            String milestoneTitle,
            int revision,
            String textContent,
            String reportFileName,
            String repositoryUrl,
            String demonstrationUrl,
            String notes,
            SubmissionStatus status,
            String submittedByName,
            String submittedAt,
            List<ProjectFeedback> feedback) {}

    public record ProjectParticipant(
            long userId,
            String name,
            String email,
            String rollNumber,
            String collegeName,
            String departmentName,
            String teamName) {}

    public record Project(
            long id,
            String title,
            String description,
            Long opportunityId,
            String opportunityTitle,
            ExposureType exposureType,
            long industryId,
            String industryName,
            Long mentorUserId,
            String mentorName,
            String mentorEmail,
            ProjectMode mode,
            String teamName,
            String objectives,
            String requirements,
            String submissionInstructions,
            int capacity,
            int enrolledCount,
            String startDate,
            String deadline,
            Integer progressPercent,
            ProjectStatus status,
            List<ProjectParticipant> participants,
            List<ProjectMilestone> milestones,
            List<ProjectSubmission> submissions,
            List<ProjectFeedback> feedbackHistory,
            String updatedAt) {}

    public record CollegeProjectMonitorRecord(
            long id,
            long studentUserId,
            String studentName,
            String studentEmail,
            String rollNumber,
            Long departmentId,
            String departmentName,
            long projectId,
            String projectTitle,
            String opportunityTitle,
            ExposureType exposureType,
            String industryName,
            String mentorName,
            String deadline,
            Integer progressPercent,
            String submissionStatus,
            ProjectStatus projectStatus) {}

    public record ProjectParticipationRequest(
            long id,
            long projectId,
            String projectTitle,
            ExposureType exposureType,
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
            Long bookingId,
            String motivation,
            String preferredTeamName,
            ProjectParticipationStatus status,
            String reviewerRemarks,
            String reviewedAt,
            String createdAt,
            String updatedAt) {}

    public record ProjectPage<T>(List<T> items, long total, int page, int size) {}

    public record ProjectFilters(
            String search,
            String exposureType,
            String status,
            String departmentId,
            String opportunityId,
            String industryId,
            int page,
            int size) {}

    public record MilestoneSave(
            String title,
            String description,
            String dueDate,
            Integer sequenceNo) {}

    public record ProjectSave(
            String title,
            String description,
            Long opportunityId,
            ExposureType exposureType,
            ProjectMode mode,
            String teamName,
            Long mentorUserId,
            String objectives,
            String requirements,
            String submissionInstructions,
            Integer capacity,
            String startDate,
            String deadline,
            Boolean publish,
            List<MilestoneSave> milestones) {}

    public record ProjectSubmissionSave(
            Long milestoneId,
            String textContent,
            String repositoryUrl,
            String demonstrationUrl,
            String notes,
            ValidatedAttachment attachment) {}

    public record ValidatedAttachment(
            String fileName,
            String mediaType,
            long sizeBytes,
            String sha256Hex,
            byte[] content) {}

    public record AttachmentDownload(
            String fileName,
            String mediaType,
            byte[] content) {}
}
