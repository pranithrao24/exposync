package com.exposync.auth;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.stereotype.Component;
import org.springframework.context.annotation.Profile;

import java.io.IOException;

@Component
@Profile("mysql & !provision-admin")
public class GoogleOAuthFailureHandler implements AuthenticationFailureHandler {
    private final GoogleOAuthFlow flow;
    private final GoogleOAuthProperties properties;

    public GoogleOAuthFailureHandler(GoogleOAuthFlow flow, GoogleOAuthProperties properties) {
        this.flow = flow;
        this.properties = properties;
    }

    @Override
    public void onAuthenticationFailure(HttpServletRequest request, HttpServletResponse response,
                                        AuthenticationException exception) throws IOException, ServletException {
        flow.clear(request);
        response.setHeader("Cache-Control", "no-store");
        response.setHeader("Referrer-Policy", "no-referrer");
        response.sendRedirect(properties.callbackPage("error", "cancelled"));
    }
}
