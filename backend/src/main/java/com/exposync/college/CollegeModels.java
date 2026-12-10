package com.exposync.college;

import java.util.List;

public final class CollegeModels {
    private CollegeModels() {}

    public record Overview(long collegeId, String collegeName, String accountName, String accountEmail,
                           long totalDepartments, long totalStudents, long verifiedStudents,
                           long pendingStudentRequests, long activeFacultyCoordinators,
                           List<Activity> recentActivity) {}

    public record CollegeProfile(long collegeId, String collegeName, String verificationStatus,
                                 String address, String contactEmail, String contactPhone, String website) {}

    public record Department(long id, String name, boolean active, long studentCount,
                             long activeCoordinatorCount) {}

    public record Student(long id, String name, String email, String rollNumber, Long departmentId,
                          String departmentName, boolean emailVerified, String accountStatus,
                          String verificationStatus, String registeredAt) {}

    public record StudentPage(List<Student> items, int page, int size, long total) {}

    public record Review(String decision, String reason, String reviewerName, String occurredAt) {}

    public record StudentDetails(Student student, List<Review> history) {}

    public record Coordinator(Long userId, Long invitationId, String name, String email,
                              Long departmentId, String departmentName, String status) {}

    public record Activity(long id, String action, String targetType, long targetId,
                           String details, String occurredAt) {}

    public record Scope(long collegeId, Long departmentId, boolean collegeAdmin) {}

    public record Statistics(long departments, long students, long verifiedStudents,
                             long pendingStudents, long activeCoordinators) {}
}
