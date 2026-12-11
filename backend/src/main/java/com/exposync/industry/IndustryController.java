package com.exposync.industry;

import com.exposync.industry.IndustryModels.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@Validated
@RequestMapping("/api/v1/industry")
@Profile("mysql & !provision-admin")
public class IndustryController {
    private final IndustryOperations industry;

    public IndustryController(IndustryOperations industry) {
        this.industry = industry;
    }

    @GetMapping("/overview")
    ResponseEntity<Overview> overview(JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(industry.overview(actor(principal)));
    }

    @GetMapping("/profile")
    ResponseEntity<IndustryProfile> profile(JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(industry.profile(actor(principal)));
    }

    @PutMapping("/profile")
    IndustryProfile updateProfile(@Valid @RequestBody ProfileRequest body, JwtAuthenticationToken principal) {
        return industry.updateProfile(actor(principal), new IndustryService.ProfileUpdate(body.industryType(),
                body.description(), body.address(), body.contactEmail(), body.contactPhone(), body.website()));
    }

    @GetMapping("/staff")
    List<StaffMember> staff(@RequestParam(defaultValue = "") @Size(max = 160) String search,
                            @RequestParam(defaultValue = "") @Size(max = 32) String role,
                            @RequestParam(defaultValue = "") @Size(max = 16) String status,
                            JwtAuthenticationToken principal) {
        return industry.staff(actor(principal), search, role, status);
    }

    @PostMapping("/staff")
    ResponseEntity<Void> inviteStaff(@Valid @RequestBody StaffInvite body, JwtAuthenticationToken principal) {
        industry.inviteStaff(actor(principal),
                new IndustryService.StaffInvite(body.displayName(), body.email(), body.role()));
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore()).build();
    }

    @PatchMapping("/staff/{userId}/status")
    ResponseEntity<Void> staffStatus(@PathVariable @Positive long userId,
                                     @Valid @RequestBody StaffStatusRequest body,
                                     JwtAuthenticationToken principal) {
        industry.setStaffActive(actor(principal), userId, body.role(), body.active());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/invitations/{id}/revoke")
    ResponseEntity<Void> revokeInvitation(@PathVariable @Positive long id, JwtAuthenticationToken principal) {
        industry.revokeInvitation(actor(principal), id);
        return ResponseEntity.noContent().build();
    }

    private static long actor(JwtAuthenticationToken principal) {
        return Long.parseLong(principal.getName());
    }

    public record ProfileRequest(@Size(max = 120) String industryType,
                                 @Size(max = 1000) String description,
                                 @Size(max = 500) String address,
                                 @Email @Size(max = 254) String contactEmail,
                                 @Size(max = 40) String contactPhone,
                                 @Size(max = 255) String website) {}
    public record StaffInvite(@NotBlank @Size(max = 120) String displayName,
                              @NotBlank @Email @Size(max = 254) String email,
                              @NotBlank @Size(max = 32) String role) {}
    public record StaffStatusRequest(@NotBlank @Size(max = 32) String role, @NotNull Boolean active) {}
}
