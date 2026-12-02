package com.deepcommerce.adminbff.infrastructure.security;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Set;

/**
 * Review mode temporary authorization (RP-B7).
 * Security officer self-activates via MFA+reason → 72h read-only on sc:rol/usr/aud.
 * sys_admin can revoke. Auto-expiry with watermark.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReviewModeService {

    private final StringRedisTemplate redisTemplate;

    static final Set<String> REVIEW_PERMISSIONS = Set.of("sc:rol:view", "sc:usr:view", "sc:aud:view");
    private static final Duration REVIEW_TTL = Duration.ofHours(72);
    private static final String KEY_PREFIX = "review_mode:";

    public boolean activate(String userId, String reason) {
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("Reason is required for review mode activation");
        }
        String expiry = Instant.now().plus(REVIEW_TTL).toString();
        String value = reason + "|" + expiry;
        redisTemplate.opsForValue().set(KEY_PREFIX + userId, value, REVIEW_TTL);
        log.info("Review mode activated for user={}, expiry={}, reason={}", userId, expiry, reason);
        return true;
    }

    public boolean revoke(String userId, String revokedBy) {
        Boolean deleted = redisTemplate.delete(KEY_PREFIX + userId);
        log.info("Review mode revoked for user={} by={}, deleted={}", userId, revokedBy, deleted);
        return Boolean.TRUE.equals(deleted);
    }

    public ReviewModeStatus getStatus(String userId) {
        String value = redisTemplate.opsForValue().get(KEY_PREFIX + userId);
        if (value == null) {
            return new ReviewModeStatus(false, null, null);
        }
        String[] parts = value.split("\\|", 2);
        String reason = parts[0];
        String expiry = parts.length > 1 ? parts[1] : null;
        boolean active = expiry != null && Instant.parse(expiry).isAfter(Instant.now());
        return new ReviewModeStatus(active, reason, expiry);
    }

    public Set<String> reviewModePermissions() {
        return REVIEW_PERMISSIONS;
    }

    public record ReviewModeStatus(boolean active, String reason, String expiry) {}
}
