package com.exposync.auth;

import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.type.AnnotatedTypeMetadata;

public final class GoogleOAuthEnabledCondition implements Condition {
    @Override
    public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
        String clientId = context.getEnvironment().getProperty("EXPOSYNC_GOOGLE_CLIENT_ID", "").strip();
        String clientSecret = context.getEnvironment().getProperty("EXPOSYNC_GOOGLE_CLIENT_SECRET", "").strip();
        return !clientId.isEmpty() && !clientSecret.isEmpty();
    }
}
