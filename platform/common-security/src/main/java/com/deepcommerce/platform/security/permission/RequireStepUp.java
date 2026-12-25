package com.deepcommerce.platform.security.permission;

import java.lang.annotation.*;

/**
 * Marks an endpoint that requires fresh MFA/step-up authentication in addition to the
 * declared permission. High-risk permission keys are also enforced automatically through
 * {@link PermissionCatalog}; this annotation exists for explicit documentation and future
 * endpoint-level overrides.
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface RequireStepUp {
}
