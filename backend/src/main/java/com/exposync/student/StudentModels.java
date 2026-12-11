package com.exposync.student;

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
}
