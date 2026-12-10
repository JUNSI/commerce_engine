package com.deepcommerce.inventory.infrastructure.redis;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;

import java.util.Collections;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class StockRedisService {
    private final StringRedisTemplate redisTemplate;

    private static final String RESERVE_LUA = """
            local available = redis.call('GET', KEYS[1])
            if available == false then
                return -1
            end
            local qty = tonumber(ARGV[1])
            local current = tonumber(available)
            if current < qty then
                return -2
            end
            redis.call('DECRBY', KEYS[1], qty)
            redis.call('INCRBY', KEYS[2], qty)
            return 1
            """;

    private static final String RELEASE_LUA = """
            local reserved = redis.call('GET', KEYS[2])
            if reserved == false then
                return -1
            end
            local qty = tonumber(ARGV[1])
            local current = tonumber(reserved)
            if current < qty then
                return -2
            end
            redis.call('DECRBY', KEYS[2], qty)
            redis.call('INCRBY', KEYS[1], qty)
            return 1
            """;

    private static final String CONVERT_HOLD_LUA = """
            local reserved = redis.call('GET', KEYS[1])
            if reserved == false then
                return -1
            end
            local qty = tonumber(ARGV[1])
            local current = tonumber(reserved)
            if current < qty then
                return -2
            end
            redis.call('DECRBY', KEYS[1], qty)
            redis.call('INCRBY', KEYS[2], qty)
            return 1
            """;

    private static final String DEDUCT_LOCKED_LUA = """
            local locked = redis.call('GET', KEYS[1])
            if locked == false then
                return -1
            end
            local qty = tonumber(ARGV[1])
            local current = tonumber(locked)
            if current < qty then
                return -2
            end
            redis.call('DECRBY', KEYS[1], qty)
            return 1
            """;

    private static final String INIT_STOCK_LUA = """
            redis.call('SET', KEYS[1], ARGV[1])
            redis.call('SET', KEYS[2], ARGV[2])
            redis.call('SET', KEYS[3], ARGV[3])
            return 1
            """;

    private final RedisScript<Long> reserveScript = RedisScript.of(RESERVE_LUA, Long.class);
    private final RedisScript<Long> releaseScript = RedisScript.of(RELEASE_LUA, Long.class);
    private final RedisScript<Long> convertHoldScript = RedisScript.of(CONVERT_HOLD_LUA, Long.class);
    private final RedisScript<Long> deductLockedScript = RedisScript.of(DEDUCT_LOCKED_LUA, Long.class);
    private final RedisScript<Long> initStockScript = RedisScript.of(INIT_STOCK_LUA, Long.class);

    public void reserve(String sku, int quantity) {
        String availableKey = "stock:available:" + sku;
        String reservedKey = "stock:reserved:" + sku;
        List<String> keys = List.of(availableKey, reservedKey);
        Long result = redisTemplate.execute(reserveScript, keys, String.valueOf(quantity));
        if (result == null || result == -1) {
            throw new DcException(DcErrorCode.INVENTORY_RESERVE_FAILED, "SKU not found in cache: " + sku);
        }
        if (result == -2) {
            throw new DcException(DcErrorCode.INVENTORY_INSUFFICIENT, "Insufficient stock for SKU: " + sku);
        }
        log.info("Reserved {} units of {}", quantity, sku);
    }

    public void release(String sku, int quantity) {
        String availableKey = "stock:available:" + sku;
        String reservedKey = "stock:reserved:" + sku;
        List<String> keys = List.of(availableKey, reservedKey);
        Long result = redisTemplate.execute(releaseScript, keys, String.valueOf(quantity));
        if (result == null || result < 0) {
            throw new DcException(DcErrorCode.INVENTORY_RESERVE_FAILED, "Failed to release stock for SKU: " + sku);
        }
        log.info("Released {} units of {}", quantity, sku);
    }

    public void convertHold(String sku, int quantity) {
        String reservedKey = "stock:reserved:" + sku;
        String lockedKey = "stock:locked:" + sku;
        List<String> keys = List.of(reservedKey, lockedKey);
        Long result = redisTemplate.execute(convertHoldScript, keys, String.valueOf(quantity));
        if (result == null || result == -1) {
            throw new DcException(DcErrorCode.INVENTORY_RESERVE_FAILED, "SKU not found in cache: " + sku);
        }
        if (result == -2) {
            throw new DcException(DcErrorCode.INVENTORY_INSUFFICIENT, "Reserved quantity less than convert quantity for SKU: " + sku);
        }
        log.info("Converted hold {} units of {}", quantity, sku);
    }

    public void deductLocked(String sku, int quantity) {
        String lockedKey = "stock:locked:" + sku;
        List<String> keys = List.of(lockedKey);
        Long result = redisTemplate.execute(deductLockedScript, keys, String.valueOf(quantity));
        if (result == null || result == -1) {
            throw new DcException(DcErrorCode.INVENTORY_RESERVE_FAILED, "SKU not found in cache: " + sku);
        }
        if (result == -2) {
            throw new DcException(DcErrorCode.INVENTORY_INSUFFICIENT, "Locked quantity less than deduct quantity for SKU: " + sku);
        }
        log.info("Deducted locked {} units of {}", quantity, sku);
    }

    public Integer getReserved(String sku) {
        String value = redisTemplate.opsForValue().get("stock:reserved:" + sku);
        return parseIntOrNull(sku, value);
    }

    public Integer getLocked(String sku) {
        String value = redisTemplate.opsForValue().get("stock:locked:" + sku);
        return parseIntOrNull(sku, value);
    }

    public boolean exists(String sku) {
        return Boolean.TRUE.equals(redisTemplate.hasKey("stock:available:" + sku));
    }

    public void initStock(String sku, int available, int reserved, int locked) {
        String availableKey = "stock:available:" + sku;
        String reservedKey = "stock:reserved:" + sku;
        String lockedKey = "stock:locked:" + sku;
        List<String> keys = List.of(availableKey, reservedKey, lockedKey);
        Long result = redisTemplate.execute(initStockScript, keys,
                String.valueOf(available), String.valueOf(reserved), String.valueOf(locked));
        if (result == null || result < 0) {
            throw new DcException(DcErrorCode.INVENTORY_RESERVE_FAILED, "Failed to init stock in Redis for SKU: " + sku);
        }
        // Set TTL to prevent stale cache from lingering indefinitely
        Duration ttl = Duration.ofMinutes(30);
        redisTemplate.expire(availableKey, ttl);
        redisTemplate.expire(reservedKey, ttl);
        redisTemplate.expire(lockedKey, ttl);
        log.debug("Initialized Redis stock for {}: available={}, reserved={}, locked={}", sku, available, reserved, locked);
    }

    private Integer parseIntOrNull(String sku, String value) {
        if (value == null) return null;
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            log.warn("Invalid stock value for SKU {}: {}", sku, value);
            return null;
        }
    }

    public Integer getAvailable(String sku) {
        String value = redisTemplate.opsForValue().get("stock:available:" + sku);
        if (value == null) {
            return null;
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            log.warn("Invalid stock value for SKU {}: {}", sku, value);
            return null;
        }
    }

    public void syncToRedis(String sku, int availableQty, int reservedQty, int lockedQty) {
        String availableKey = "stock:available:" + sku;
        String reservedKey = "stock:reserved:" + sku;
        String lockedKey = "stock:locked:" + sku;
        Duration ttl = Duration.ofMinutes(30);
        if (exists(sku)) {
            redisTemplate.opsForValue().set(availableKey, String.valueOf(availableQty));
            redisTemplate.opsForValue().set(reservedKey, String.valueOf(reservedQty));
            redisTemplate.opsForValue().set(lockedKey, String.valueOf(lockedQty));
            redisTemplate.expire(availableKey, ttl);
            redisTemplate.expire(reservedKey, ttl);
            redisTemplate.expire(lockedKey, ttl);
        } else {
            initStock(sku, availableQty, reservedQty, lockedQty);
        }
        log.debug("Synced stock for {}: available={}, reserved={}, locked={}", sku, availableQty, reservedQty, lockedQty);
    }
}
