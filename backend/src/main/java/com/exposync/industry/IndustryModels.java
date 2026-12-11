package com.exposync.industry;

import java.util.List;

public final class IndustryModels {
    private IndustryModels() {}

    public record Overview(long industryId, String industryName, String accountName, String accountEmail,
                           String industryRole, boolean canManageStaff, Long activeSupervisors,
                           Long activeMentors, Long pendingInvitations, List<Activity> recentActivity) {}

    public record IndustryProfile(long industryId, String industryName, String verificationStatus,
                                  String accountName, String accountEmail, String industryType,
                                  String description, String address, String contactEmail,
                                  String contactPhone, String website) {}

    public record StaffMember(Long userId, Long invitationId, String name, String email,
                              String role, String status, String accountStatus,
                              boolean emailVerified, String createdAt) {}

    public record Activity(long id, String action, String targetType, long targetId,
                           String details, String occurredAt) {}

    public record Scope(long industryId, boolean industryAdmin, List<String> staffRoles) {}

    public record Statistics(long activeSupervisors, long activeMentors, long pendingInvitations) {}
}
