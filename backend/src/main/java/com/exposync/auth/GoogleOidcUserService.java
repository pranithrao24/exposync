package com.exposync.auth;

import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserService;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUserAuthority;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class GoogleOidcUserService extends OidcUserService {
    private final GoogleIdentityVerifier verifier;

    public GoogleOidcUserService(GoogleIdentityVerifier verifier) {
        this.verifier = verifier;
    }

    @Override
    public OidcUser loadUser(OidcUserRequest request) {
        var idToken = request.getIdToken();
        verifier.verify(idToken, request.getClientRegistration().getClientId());
        return new DefaultOidcUser(List.of(new OidcUserAuthority(idToken)), idToken, "sub");
    }
}
