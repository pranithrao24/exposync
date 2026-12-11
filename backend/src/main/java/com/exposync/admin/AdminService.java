package com.exposync.admin;

import com.exposync.notification.NotificationEventSink;
import com.exposync.notification.NotificationModels.NotificationType;
import com.exposync.user.RoleCode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.web.server.ResponseStatusException;

import java.util.Arrays;
import java.util.Locale;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.exposync.admin.AdminModels.*;
import static org.springframework.http.HttpStatus.*;

@Service
@Profile("mysql & !provision-admin")
public class AdminService {
    private final AdminRepository repo;
    private final NotificationEventSink notifications;

    public AdminService(AdminRepository repo) {
        this(repo, NotificationEventSink.NOOP);
    }

    @Autowired
    public AdminService(AdminRepository repo, NotificationEventSink notifications) {
        this.repo = repo;
        this.notifications = notifications == null ? NotificationEventSink.NOOP : notifications;
    }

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
        int revision = organization.applicationRevision();
        return new OrganizationDetails(organization, repo.representatives(id), repo.documents(id, revision),
                repo.previousDocuments(id, revision));
    }

    public Page<Audit> audit(int page, int size) { return repo.audit(page, size); }

    @Transactional
    public void attachEvidence(long actor, long organization, List<VerificationEvidence.Document> evidence) {
        var application = lockOrganization(organization);
        requireState(application, OrganizationStatus.PENDING);
        if (!repo.documents(organization, application.applicationRevision()).isEmpty()) {
            throw new ResponseStatusException(CONFLICT, "This application already has verification documents.");
        }
        for (var document : evidence) {
            repo.attachEvidence(organization, actor, document, application.applicationRevision());
        }
        repo.audit(actor, "DOCUMENTS_ATTACHED", "ORGANIZATION", organization, "SUCCESS", null);
    }

    @Transactional
    public DocumentContent download(long actor, long organization, long document) {
        var content = repo.documentContent(organization, document)
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
        repo.audit(actor, "DOCUMENT_DOWNLOADED", "DOCUMENT", document, "SUCCESS", null);
        return content;
    }

    @Transactional
    public void review(long actor, long organization, long document, boolean accepted, String reason) {
        var application = lockOrganization(organization);
        requireState(application, OrganizationStatus.PENDING);
        if (!repo.reviewDocument(organization, document, actor, accepted, reason, application.applicationRevision())) {
            throw new ResponseStatusException(NOT_FOUND);
        }
        repo.audit(actor, "DOCUMENT_REVIEWED", "DOCUMENT", document, accepted ? "ACCEPTED" : "REJECTED", reason);
    }

    @Transactional
    public void organizationAction(long actor, long id, OrganizationAction action, String reason, Integer revision) {
        var organization = lockOrganization(id);
        if ((action == OrganizationAction.APPROVE || action == OrganizationAction.REJECT)
                && (revision == null ? 1 : revision) != organization.applicationRevision()) {
            throw new ResponseStatusException(CONFLICT, "The application changed. Reload it before making a decision.");
        }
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
        if (action == OrganizationAction.APPROVE || action == OrganizationAction.REJECT) {
            List<Long> orgAdmins = repo.organizationAdminUsers(id, organization.kind());
            String path = organization.kind() == OrganizationKind.COLLEGE ? "/college" : "/industry";
            String title = action == OrganizationAction.APPROVE
                    ? "Organization verification approved" : "Organization verification rejected";
            String desc = action == OrganizationAction.APPROVE
                    ? organization.name() + " has been verified by Platform Administration."
                    : organization.name() + " verification was rejected: " + (reason == null ? "Review required." : reason);
            notifications.emitToUsers(
                    orgAdmins,
                    "org-" + action.name().toLowerCase(Locale.ROOT) + "-" + id + "-r" + organization.applicationRevision(),
                    NotificationType.ORGANIZATION_APPROVAL,
                    title, desc, path, "Open Dashboard");
        }
    }

    private void approve(long actor, Organization organization) {
        requireState(organization, OrganizationStatus.PENDING);
        long id = organization.id();
        var evidence = repo.documents(id, organization.applicationRevision());
        var accepted = evidence.stream().filter(doc -> Boolean.TRUE.equals(doc.accepted())).map(Document::category).toList();
        if (!accepted.containsAll(VerificationEvidence.categories(organization.kind()))) {
            throw new ResponseStatusException(CONFLICT, "Accept all required verification documents before approval.");
        }
        int updated = repo.approveOrganization(actor, id, organization.kind());
        if (updated == 0) throw new ResponseStatusException(CONFLICT, "A pending email-verified representative is required.");
    }

    public Application application(long applicant) {
        return repo.application(applicant).orElseThrow(() -> new ResponseStatusException(FORBIDDEN));
    }

    public boolean eligibleApplicant(long applicant) {
        return repo.application(applicant).isPresent();
    }

    public ApplicationDetails applicationDetails(long applicant) {
        var application = application(applicant);
        return new ApplicationDetails(application, repo.documents(application.organizationId(), application.applicationRevision()),
                repo.rejectionReasons(application.organizationId()));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void reviseApplication(long applicant, int expectedRevision, String organizationName, String displayName,
                                  List<VerificationEvidence.Document> replacements) {
        long organization = application(applicant).organizationId();
        lockOrganization(organization);
        repo.lockAccount(applicant);
        var current = application(applicant);
        if (current.organizationId() != organization || current.applicationRevision() != expectedRevision) {
            throw new ResponseStatusException(CONFLICT, "Your application changed. Reload it before submitting.");
        }
        boolean rejected = current.status() == OrganizationStatus.REJECTED;
        if (!rejected && replacements.isEmpty()) {
            throw new ResponseStatusException(BAD_REQUEST, "Select at least one replacement document.");
        }
        var prior = repo.documents(organization, expectedRevision).stream()
                .collect(Collectors.toMap(Document::category, Function.identity()));
        var fresh = replacements.stream().collect(Collectors.toMap(VerificationEvidence.Document::category, Function.identity()));
        var categories = VerificationEvidence.categories(current.kind());
        for (String category : categories) {
            var original = prior.get(category);
            if (!fresh.containsKey(category) && (original == null || Boolean.FALSE.equals(original.accepted()))) {
                throw new ResponseStatusException(BAD_REQUEST, "Replace all rejected documents and supply any missing documents.");
            }
        }
        int revision = expectedRevision + 1;
        repo.reviseApplication(organization, applicant, organizationName, displayName, revision);
        for (String category : categories) {
            var replacement = fresh.get(category);
            if (replacement != null) repo.attachEvidence(organization, applicant, replacement, revision);
            else repo.carryForwardEvidence(organization, prior.get(category).id(), revision);
        }
        repo.audit(applicant, rejected ? "APPLICATION_RESUBMITTED" : "EVIDENCE_REPLACED", "ORGANIZATION",
                organization, "SUCCESS", "Application revision " + revision);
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
