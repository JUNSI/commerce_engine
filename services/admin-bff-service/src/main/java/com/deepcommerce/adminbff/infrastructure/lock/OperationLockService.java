package com.deepcommerce.adminbff.infrastructure.lock;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class OperationLockService {
    private final StringRedisTemplate redisTemplate;

    private static final RedisScript<Long> RELEASE = RedisScript.of("""
            if redis.call('get', KEYS[1]) == ARGV[1] then
                return redis.call('del', KEYS[1])
            end
            return 0
            """, Long.class);

    interface Lease extends AutoCloseable {
        @Override
        void close();
    }

    Optional<Lease> tryLock(String resourceType, String resourceId, Duration ttl) {
        String key = buildKey(resourceType, resourceId);
        String token = UUID.randomUUID().toString();
        if (!Boolean.TRUE.equals(redisTemplate.opsForValue().setIfAbsent(key, token, ttl))) {
            return Optional.empty();
        }
        // The lease may expire and be acquired again before this request finishes.
        return Optional.of(() -> redisTemplate.execute(RELEASE, List.of(key), token));
    }

    public boolean isLocked(String resourceType, String resourceId) {
        String key = buildKey(resourceType, resourceId);
        return Boolean.TRUE.equals(redisTemplate.hasKey(key));
    }

    private String buildKey(String resourceType, String resourceId) {
        return "op:lock:" + resourceType + ":" + resourceId;
    }
}
