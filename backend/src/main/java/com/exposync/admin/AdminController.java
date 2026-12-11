package com.exposync.admin;

import com.exposync.user.RoleCode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.context.annotation.Profile;
import org.springframework.http.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Locale;

import static com.exposync.admin.AdminModels.*;

@RestController
@RequestMapping("/api/v1")
@Profile("mysql & !provision-admin")
public class AdminController {
    private final AdminService admin;

    public AdminController(AdminService admin) { this.admin = admin; }

    @GetMapping("/admin/overview")
    Overview overview() { return admin.overview(); }

    @GetMapping("/admin/organizations")
    Page<Organization> organizations(@RequestParam(required=false) OrganizationKind kind,
                                     @RequestParam(required=false) OrganizationStatus status,
                                     @RequestParam(defaultValue="") @Size(max=160) String search,
                                     @RequestParam(defaultValue="0") @Min(0) int page,
                                     @RequestParam(defaultValue="20") @Min(1) @Max(100) int size) {
        return admin.organizations(kind, status, search, page, size);
    }

    @GetMapping("/admin/organizations/{id}")
    OrganizationDetails organization(@PathVariable long id) { return admin.organization(id); }

    @PostMapping("/admin/organizations/{id}/decision")
    ResponseEntity<Void> organizationDecision(@PathVariable long id, @Valid @RequestBody OrgDecision body,
                                               JwtAuthenticationToken principal) {
        admin.organizationAction(actor(principal), id, body.action(), body.reason().strip(), body.applicationRevision());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/verification/organizations")
    List<LegacyPending> legacyQueue() {
        return admin.legacyQueue();
    }

    @PostMapping("/verification/organizations/{id}/approve")
    ResponseEntity<Void> legacyApprove(@PathVariable long id, @RequestBody LegacyConfirmation body,
                                       JwtAuthenticationToken principal) {
        if (!body.identityAndEmailVerified()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        admin.organizationAction(actor(principal), id, OrganizationAction.APPROVE,
                "Administrator confirmed identity and affiliation.", null);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/admin/organizations/{organization}/documents/{document}")
    ResponseEntity<byte[]> document(@PathVariable long organization, @PathVariable long document,
                                    JwtAuthenticationToken principal) {
        var evidence = admin.download(actor(principal), organization, document);
        boolean pdf = MediaType.APPLICATION_PDF_VALUE.equals(evidence.mediaType());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(pdf ? MediaType.APPLICATION_PDF : MediaType.IMAGE_PNG)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"verification-" + document + (pdf ? ".pdf" : ".png") + "\"")
                .header("X-Content-Type-Options", "nosniff")
                .body(evidence.content());
    }

    @PostMapping(value = "/admin/organizations/{organization}/documents", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ResponseEntity<Void> attachEvidence(@PathVariable long organization, @RequestPart MultipartFile institution,
                                       @RequestPart(required = false) MultipartFile affiliation,
                                       @RequestPart MultipartFile representative, JwtAuthenticationToken principal) {
        var kind = admin.organization(organization).organization().kind().name().toLowerCase(Locale.ROOT);
        admin.attachEvidence(actor(principal), organization, VerificationEvidence.read(kind, institution, affiliation, representative));
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/admin/organizations/{organization}/documents/{document}/review")
    ResponseEntity<Void> review(@PathVariable long organization, @PathVariable long document,
                                @Valid @RequestBody Review body, JwtAuthenticationToken principal) {
        admin.review(actor(principal), organization, document, body.accepted(), body.reason().strip());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/admin/users")
    Page<Person> users(@RequestParam(required=false) RoleCode role,
                       @RequestParam(required=false) AccountStatus status,
                       @RequestParam(defaultValue="") @Size(max=160) String search,
                       @RequestParam(defaultValue="0") @Min(0) int page,
                       @RequestParam(defaultValue="20") @Min(1) @Max(100) int size) {
        return admin.people(role, status, search, page, size);
    }

    @GetMapping("/admin/users/{id}")
    Person user(@PathVariable long id) { return admin.person(id); }

    @PostMapping("/admin/users/{id}/status")
    ResponseEntity<Void> accountStatus(@PathVariable long id, @Valid @RequestBody UserDecision body,
                                       JwtAuthenticationToken principal) {
        admin.accountAction(actor(principal), id, body.action(), body.reason().strip());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/admin/audit")
    Page<Audit> audit(@RequestParam(defaultValue="0") @Min(0) int page,
                      @RequestParam(defaultValue="20") @Min(1) @Max(100) int size) {
        return admin.audit(page, size);
    }

    private long actor(JwtAuthenticationToken principal) { return Long.parseLong(principal.getName()); }

    record OrgDecision(@NotNull OrganizationAction action, @NotBlank @Size(max=500) String reason,
                       @Positive Integer applicationRevision) {}
    record UserDecision(@NotNull AccountAction action, @NotBlank @Size(max=500) String reason) {}
    record Review(@NotNull Boolean accepted, @NotBlank @Size(max=500) String reason) {}
    record LegacyConfirmation(boolean identityAndEmailVerified) {}
}
