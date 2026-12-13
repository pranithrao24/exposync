package com.exposync.student;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

public final class StudentModels {
    private StudentModels() {}

    public record UpcomingSession(
            long id,
            String opportunityTitle,
            String exposureType,
            String startsAt,
            String status) {}

    public record StudentActivity(
            long id,
            String action,
            String module,
            String details,
            String occurredAt) {}

    public record EmergencyContact(
            Long id,
            String contactName,
            String relationship,
            String phone) {}

    public record SafetyConsent(
            String policyVersion,
            boolean accepted,
            String acceptedAt) {}

    public record StudentOverview(
            long studentId,
            String fullName,
            String email,
            Long collegeId,
            String collegeName,
            Long departmentId,
            String departmentName,
            String rollNumber,
            String accountStatus,
            String verificationStatus,
            Long totalBookings,
            Long completedExposures,
            Long certificatesEarned,
            Long activeProjects,
            List<UpcomingSession> upcomingSessions,
            List<StudentActivity> recentActivity) {}

    public record StudentProfile(
            long studentId,
            String fullName,
            String email,
            Long collegeId,
            String collegeName,
            Long departmentId,
            String departmentName,
            String rollNumber,
            String accountStatus,
            String verificationStatus,
            boolean emailVerified,
            String registeredAt,
            EmergencyContact emergencyContact,
            SafetyConsent safetyConsent) {}

    public record UpdateEmergencyContactRequest(
            @NotBlank @Size(min = 2, max = 120) String contactName,
            @NotBlank @Size(min = 2, max = 80) String relationship,
            @NotBlank @Size(min = 7, max = 40) String phone) {}

    public record SubmitSafetyConsentRequest(
            @NotBlank
            @Size(min = 1, max = 32)
            @Pattern(regexp = "^[A-Za-z0-9._-]+$", message = "policyVersion contains unsupported characters.")
            String policyVersion,
            @NotNull Boolean accepted) {}
}
