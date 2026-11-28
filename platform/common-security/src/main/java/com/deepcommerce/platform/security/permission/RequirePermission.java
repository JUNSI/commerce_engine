package com.deepcommerce.platform.security.permission;

import java.lang.annotation.*;

/**
 * Endpoint-level permission annotation consumed by admin-bff auth interceptor.
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface RequirePermission {
    String value();
}
