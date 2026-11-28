package com.deepcommerce.adminbff.infrastructure.lock;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
public class OperationLockService {
    private final StringRedisTemplate redisTemplate;

    public boolean tryLock(String resourceType, String resourceId, String operator, Duration ttl) {
        String key = buildKey(resourceType, resourceId);
        String value = operator + ":" + UUID.randomUUID();
        Boolean acquired = redisTemplate.opsForValue().setIfAbsent(key, value, ttl);
        if (Boolean.TRUE.equals(acquired)) {
            log.info("Lock acquired for {}/{} by {}", resourceType, resourceId, operator);
        }
        return Boolean.TRUE.equals(acquired);
    }

    public void unlock(String resourceType, String resourceId) {
        String key = buildKey(resourceType, resourceId);
        redisTemplate.delete(key);
        log.info("Lock released for {}/{}", resourceType, resourceId);
    }

    public String getLockOwner(String resourceType, String resourceId) {
        String key = buildKey(resourceType, resourceId);
        String value = redisTemplate.opsForValue().get(key);
        if (value != null && value.contains(":")) {
            return value.split(":")[0];
        }
        return value;
    }

    public boolean isLocked(String resourceType, String resourceId) {
        String key = buildKey(resourceType, resourceId);
        return Boolean.TRUE.equals(redisTemplate.hasKey(key));
    }

    private String buildKey(String resourceType, String resourceId) {
        return "op:lock:" + resourceType + ":" + resourceId;
    }
}
