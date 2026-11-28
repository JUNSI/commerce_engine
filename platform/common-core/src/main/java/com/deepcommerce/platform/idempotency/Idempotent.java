package com.deepcommerce.platform.idempotency;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a controller method as idempotent.
 * The aspect will:
 * 1. Require Idempotency-Key header on write methods (POST/PUT/PATCH/DELETE).
 * 2. Store the request key + response on first invocation.
 * 3. Return the stored response on replay (same key within TTL).
 *
 * Attributes:
 * - ttlMinutes: how long the idempotency record is kept (default 24h).
 * - keyExpression: SpEL expression to extract the business key from method args
 *   (fallback to Idempotency-Key header if empty).
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface Idempotent {

    /** TTL in minutes for the idempotency record. */
    int ttlMinutes() default 1440;

    /** SpEL expression to build a compound key; empty = use header only. */
    String keyExpression() default "";

    /** Whether to enforce the header presence (throw 400 if missing on write methods). */
    boolean enforceHeader() default true;
}
