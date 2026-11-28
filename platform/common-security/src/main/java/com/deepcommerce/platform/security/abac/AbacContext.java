package com.deepcommerce.platform.security.abac;

import lombok.Builder;
import lombok.Data;

import java.util.Set;

/**
 * ABAC context attached to the current request.
 */
@Data
@Builder
public class AbacContext {
    private String userId;
    private Set<String> roles;
    private Set<String> storeScope;
    private Set<String> channelScope;
    private Set<String> brandScope;
    private boolean reviewMode;
    private String reviewModeExpiry;
}
