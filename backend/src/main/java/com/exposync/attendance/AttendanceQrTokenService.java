package com.exposync.attendance;

import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

@Component
@Profile("mysql & !provision-admin")
public class AttendanceQrTokenService {
    public static final int DEFAULT_TTL_SECONDS = 300;
    public static final int DEFAULT_EARLY_OPEN_MINUTES = 30;
    public static final int DEFAULT_LATE_CLOSE_MINUTES = 60;
    private static final int MIN_TTL_SECONDS = 60;
    private static final int MAX_TTL_SECONDS = 3600;
    private static final int MAX_WINDOW_GRACE_MINUTES = 1440;

    private final SecureRandom random = new SecureRandom();
    private final int ttlSeconds;
    private final int earlyOpenMinutes;
    private final int lateCloseMinutes;

    public AttendanceQrTokenService(Environment environment) {
        this.ttlSeconds = parseBoundedInt(
                environment, "EXPOSYNC_ATTENDANCE_QR_TTL_SECONDS",
                DEFAULT_TTL_SECONDS, MIN_TTL_SECONDS, MAX_TTL_SECONDS, "Attendance QR TTL");
        this.earlyOpenMinutes = parseBoundedInt(
                environment, "EXPOSYNC_ATTENDANCE_EARLY_OPEN_MINUTES",
                DEFAULT_EARLY_OPEN_MINUTES, 0, MAX_WINDOW_GRACE_MINUTES, "Attendance early-open grace");
        this.lateCloseMinutes = parseBoundedInt(
                environment, "EXPOSYNC_ATTENDANCE_LATE_CLOSE_MINUTES",
                DEFAULT_LATE_CLOSE_MINUTES, 0, MAX_WINDOW_GRACE_MINUTES, "Attendance late-close grace");
    }

    public int ttlSeconds() {
        return ttlSeconds;
    }

    public int earlyOpenMinutes() {
        return earlyOpenMinutes;
    }

    public int lateCloseMinutes() {
        return lateCloseMinutes;
    }

    private static int parseBoundedInt(
            Environment environment, String propertyName, int defaultValue, int min, int max, String label) {
        String configured = environment.getProperty(propertyName, "").strip();
        if (configured.isEmpty()) {
            return defaultValue;
        }
        int parsed;
        try {
            parsed = Integer.parseInt(configured);
        } catch (NumberFormatException invalid) {
            throw new IllegalStateException(label + " must be an integer value.");
        }
        if (parsed < min || parsed > max) {
            throw new IllegalStateException(label + " must be between " + min + " and " + max + ".");
        }
        return parsed;
    }

    public String generateOpaqueToken() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public String digestHex(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new IllegalArgumentException("QR token must not be blank.");
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(rawToken.strip().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 algorithm is unavailable.", error);
        }
    }
}
