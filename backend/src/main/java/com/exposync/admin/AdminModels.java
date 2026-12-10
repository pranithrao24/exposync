package com.exposync.admin;

import java.time.LocalDateTime;
import java.util.List;

public final class AdminModels {
    private AdminModels() {}

    public enum OrganizationKind { COLLEGE, INDUSTRY }
    public enum OrganizationStatus { PENDING, VERIFIED, REJECTED, SUSPENDED }
    public enum AccountStatus { PENDING_VERIFICATION, ACTIVE, SUSPENDED, DISABLED }
    public enum OrganizationAction { APPROVE, REJECT, SUSPEND, REACTIVATE }
    public enum AccountAction { SUSPEND, REACTIVATE }

    public record Page<T>(List<T> items, long total, int page, int size) {}
    public record Organization(long id, String name, OrganizationKind kind, OrganizationStatus status,
                               LocalDateTime verifiedAt, long studentCount, long staffCount) {}
    public record Person(long id, String name, String email, String roles, AccountStatus status,
                         boolean emailVerified, boolean googleLinked, Long organizationId, String organization,
                         boolean institutionApproved, LocalDateTime createdAt) {}
    public record Document(long id, String category, LocalDateTime createdAt, Boolean accepted,
                           LocalDateTime reviewedAt, String reviewReason) {}
    public record OrganizationDetails(Organization organization, List<Person> representatives, List<Document> documents) {}
    public record LegacyPending(long id, String name, OrganizationKind kind, String email) {}
    public record Registration(long id, String name, String type, LocalDateTime createdAt) {}
    public record Audit(long id, long actorId, String action, String targetType, long targetId,
                        LocalDateTime occurredAt, String outcome, String reason) {}
    public record Statistics(long colleges, long verifiedColleges, long industries, long verifiedIndustries,
                             long students, long activeUsers, long pendingOrganizations, long restrictedUsers) {}
    public record Overview(Statistics statistics, List<Registration> recentRegistrations, List<Audit> recentActivity) {}
}
