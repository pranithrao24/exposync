package com.exposync.auth;

import com.exposync.user.RoleCode;
import com.exposync.admin.VerificationEvidence.Document;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

@Component
public final class GoogleOAuthFlow {
    private static final String INTENT_ATTRIBUTE = GoogleOAuthFlow.class.getName() + ".intent";
    private static final Duration MAX_AGE = Duration.ofMinutes(10);

    public void beginLogin(HttpServletRequest request) {
        begin(request, new Intent(Type.LOGIN, Instant.now(), null, null, null, null, null, null, List.of()));
    }

    public void beginRegistration(HttpServletRequest request, RoleCode role, String displayName,
                                  Long collegeId, String organizationName) {
        beginRegistration(request, role, displayName, collegeId, organizationName, List.of());
    }

    void beginRegistration(HttpServletRequest request, RoleCode role, String displayName,
                           Long collegeId, String organizationName, List<Document> evidence) {
        begin(request, new Intent(Type.REGISTRATION, Instant.now(), role, displayName,
                collegeId, organizationName, null, null, List.copyOf(evidence)));
    }

    public void beginLink(HttpServletRequest request, String userId, String sessionId) {
        begin(request, new Intent(Type.LINK, Instant.now(), null, null, null, null, userId, sessionId, List.of()));
    }

    public Intent consume(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session == null) return null;
        Object value = session.getAttribute(INTENT_ATTRIBUTE);
        session.removeAttribute(INTENT_ATTRIBUTE);
        if (!(value instanceof Intent intent) || !intent.createdAt().plus(MAX_AGE).isAfter(Instant.now())) {
            return null;
        }
        return intent;
    }

    public void clear(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session != null) session.removeAttribute(INTENT_ATTRIBUTE);
    }

    private static void begin(HttpServletRequest request, Intent intent) {
        HttpSession existing = request.getSession(false);
        HttpSession session = existing == null ? request.getSession(true) : existing;
        if (existing != null) request.changeSessionId();
        session.setMaxInactiveInterval((int) MAX_AGE.toSeconds());
        session.setAttribute(INTENT_ATTRIBUTE, intent);
    }

    public enum Type {
        LOGIN, REGISTRATION, LINK
    }

    public record Intent(Type type, Instant createdAt, RoleCode role, String displayName,
                         Long collegeId, String organizationName, String userId, String sessionId, List<Document> evidence) {}
}
