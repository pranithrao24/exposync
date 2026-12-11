package com.exposync.industry;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/auth/industry-invitations")
@Profile("mysql & !provision-admin")
public class IndustryInvitationController {
    private final IndustryOperations industry;

    public IndustryInvitationController(IndustryOperations industry) {
        this.industry = industry;
    }

    @PostMapping("/accept")
    ResponseEntity<Void> accept(@Valid @RequestBody InvitationAccept body, Authentication authentication) {
        Long existingUserId = authentication instanceof JwtAuthenticationToken jwt
                ? Long.parseLong(jwt.getName()) : null;
        industry.acceptInvitation(body.token(), body.password(), existingUserId);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    public record InvitationAccept(@NotBlank @Size(max = 43) String token,
                                   @Size(max = 72) String password) {}
}
