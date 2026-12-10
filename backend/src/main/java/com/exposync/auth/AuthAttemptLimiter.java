package com.exposync.auth;

import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

import static org.springframework.http.HttpStatus.TOO_MANY_REQUESTS;

final class AuthAttemptLimiter {
    private final Map<String, Attempts> attempts = new HashMap<>();

    synchronized void record(String address) {
        long now = Instant.now().getEpochSecond();
        var current = attempts.get(address);
        if (current == null || current.resetAt() <= now) {
            if (attempts.size() >= 4096) attempts.values().removeIf(entry -> entry.resetAt() <= now);
            if (attempts.size() >= 4096 && !attempts.containsKey(address)) {
                throw new ResponseStatusException(TOO_MANY_REQUESTS);
            }
            attempts.put(address, new Attempts(now + 60, 1));
        } else if (current.count() >= 10) {
            throw new ResponseStatusException(TOO_MANY_REQUESTS);
        } else {
            attempts.put(address, new Attempts(current.resetAt(), current.count() + 1));
        }
    }

    private record Attempts(long resetAt, int count) {}
}
