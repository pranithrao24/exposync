package com.exposync.auth;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.Instant;

import static org.springframework.http.HttpStatus.UNAUTHORIZED;

final class ApplicantSession {
    private static final String ATTRIBUTE = ApplicantSession.class.getName();
    private static final Duration LIFETIME = Duration.ofMinutes(20);

    private ApplicantSession() {}

    static void open(HttpServletRequest request, long applicant) {
        var existing = request.getSession(false);
        var session = existing == null ? request.getSession(true) : existing;
        if (existing != null) request.changeSessionId();
        session.setMaxInactiveInterval((int) LIFETIME.toSeconds());
        session.setAttribute(ATTRIBUTE, new Admission(applicant, Instant.now().plus(LIFETIME)));
    }

    static long require(HttpServletRequest request) {
        AuthController.requireAuthHeader(request);
        var session = request.getSession(false);
        if (session != null && session.getAttribute(ATTRIBUTE) instanceof Admission admission
                && admission.expiresAt().isAfter(Instant.now())) return admission.applicant();
        throw new ResponseStatusException(UNAUTHORIZED);
    }

    static void clear(HttpServletRequest request) {
        var session = request.getSession(false);
        if (session != null) session.removeAttribute(ATTRIBUTE);
    }

    private record Admission(long applicant, Instant expiresAt) {}
}
