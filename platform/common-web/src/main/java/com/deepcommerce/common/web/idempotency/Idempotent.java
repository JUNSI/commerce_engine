package com.deepcommerce.common.web.idempotency;

import java.lang.annotation.*;

/**
 * Marks a controller method as idempotent.
 * Requires {@code Idempotency-Key} header on requests.
 * Replays return the original response with {@code Idempotent-Replay: true} header.
 * Concurrent requests with the same key receive 409 CONFLICT.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface Idempotent {
    /** TTL in minutes for the idempotency record. Default 24h. */
    int ttlMinutes() default 1440;
}
