package com.exposync.admin;

import com.exposync.user.RoleCode;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.Arrays;
import java.util.Locale;
import java.util.List;

import static com.exposync.admin.AdminModels.*;
import static org.springframework.http.HttpStatus.*;

@Service
@Profile("mysql & !provision-admin")
public class AdminService {
    private final AdminRepository repo;

    public AdminService(AdminRepository repo) { this.repo = repo; }

    public Overview overview() { return repo.overview(); }

    public List<LegacyPending> legacyQueue() { return repo.legacyQueue(); }

    public Page<Organization> organizations(OrganizationKind kind, OrganizationStatus status, String search, int page, int size) {
        return repo.organizations(kind, status, search.strip().toLowerCase(Locale.ROOT), page, size);
    }

    public Page<Person> people(RoleCode role, AccountStatus status, String search, int page, int size) {
        return repo.people(role, status, search.strip().toLowerCase(Locale.ROOT), page, size);
    }

    public Person person(long id) {
        return repo.person(id).orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
    }

    public OrganizationDetails organization(long id) {
        var organization = repo.organization(id).orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
        return new OrganizationDetails(organization, repo.representatives(id), repo.documents(id));
    }

    public Page<Audit> audit(int page, int size) { return repo.audit(page, size); }

    @Transactional
    public void attachEvidence(long actor, long organization, List<VerificationEvidence.Document> evidence) {
        requireState(lockOrganization(organization), OrganizationStatus.PENDING);
        if (!repo.documents(organization).isEmpty()) {
            throw new ResponseStatusException(CONFLICT, "This application already has verification documents.");
        }
        for (var document : evidence) {
            repo.attachEvidence(organization, actor, document);
        }
        repo.audit(actor, "DOCUMENTS_ATTACHED", "ORGANIZATION", organization, "SUCCESS", null);
    }

    @Transactional
    public byte[] download(long actor, long organization, long document) {
        var content = repo.documentContent(organization, document)
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
        repo.audit(actor, "DOCUMENT_DOWNLOADED", "DOCUMENT", document, "SUCCESS", null);
        return content;
    }

    @Transactional
    public void review(long actor, long organization, long document, boolean accepted, String reason) {
        requireState(lockOrganization(organization), OrganizationStatus.PENDING);
        if (!repo.reviewDocument(organization, document, actor, accepted, reason)) {
            throw new ResponseStatusException(NOT_FOUND);
        }
        repo.audit(actor, "DOCUMENT_REVIEWED", "DOCUMENT", document, accepted ? "ACCEPTED" : "REJECTED", reason);
    }

    @Transactional
    public void organizationAction(long actor, long id, OrganizationAction action, String reason) {
        var organization = lockOrganization(id);
        switch (action) {
            case APPROVE -> approve(actor, organization);
            case REJECT -> {
                requireState(organization, OrganizationStatus.PENDING);
                repo.rejectOrganization(id);
            }
            case SUSPEND -> {
                requireState(organization, OrganizationStatus.VERIFIED);
                repo.suspendOrganization(id);
            }
            case REACTIVATE -> {
                requireState(organization, OrganizationStatus.SUSPENDED);
                repo.reactivateOrganization(id);
            }
        }
        repo.audit(actor, "ORGANIZATION_" + action.name(), "ORGANIZATION", id, "SUCCESS", reason);
    }

    private void approve(long actor, Organization organization) {
        requireState(organization, OrganizationStatus.PENDING);
        long id = organization.id();
        long required = organization.kind() == OrganizationKind.COLLEGE ? 3 : 2;
        var evidence = repo.documents(id);
        if (evidence.size() != required || evidence.stream().anyMatch(doc -> !Boolean.TRUE.equals(doc.accepted()))) {
            throw new ResponseStatusException(CONFLICT, "Accept all required verification documents before approval.");
        }
        int updated = repo.approveOrganization(actor, id, organization.kind());
        if (updated == 0) throw new ResponseStatusException(CONFLICT, "A pending email-verified representative is required.");
    }

    private Organization lockOrganization(long id) {
        if (!repo.lockOrganization(id)) throw new ResponseStatusException(NOT_FOUND);
        return repo.organization(id).orElseThrow();
    }

    private static void requireState(Organization organization, OrganizationStatus expected) {
        if (organization.status() != expected) throw new ResponseStatusException(CONFLICT, "Organization status changed or action unavailable.");
    }

    @Transactional
    public void accountAction(long actor, long id, AccountAction action, String reason) {
        if (actor == id) throw new ResponseStatusException(CONFLICT, "Your own account cannot be changed here.");
        // Serialize administrative account changes, including concurrent attempts to suspend two administrators.
        repo.lockAdminRole();
        var administrator = person(actor);
        if (administrator.status() != AccountStatus.ACTIVE || !administrator.emailVerified()) {
            throw new ResponseStatusException(FORBIDDEN);
        }
        var original = person(id);
        if (original.organizationId() != null) lockOrganization(original.organizationId());
        repo.lockAccount(id);
        var account = person(id);
        boolean admin = account.roles() != null && Arrays.asList(account.roles().split(",")).contains("PLATFORM_ADMIN");
        var status = switch (action) {
            case SUSPEND -> {
                if (account.status() != AccountStatus.ACTIVE) throw new ResponseStatusException(CONFLICT, "Only active accounts can be suspended.");
                if (admin && repo.countActiveAdmins() <= 1) {
                    throw new ResponseStatusException(CONFLICT, "Keep at least one active platform administrator.");
                }
                yield AccountStatus.SUSPENDED;
            }
            case REACTIVATE -> {
                if ((account.status() != AccountStatus.SUSPENDED && account.status() != AccountStatus.DISABLED)
                        || !account.emailVerified() || !(account.institutionApproved() || (admin && account.organizationId() == null))) {
                    throw new ResponseStatusException(CONFLICT, "Reactivation requires an email-verified, approved account.");
                }
                yield AccountStatus.ACTIVE;
            }
        };
        repo.changeAccountStatus(id, status);
        repo.audit(actor, "ACCOUNT_" + action.name(), "ACCOUNT", id, "SUCCESS", reason);
    }
}
