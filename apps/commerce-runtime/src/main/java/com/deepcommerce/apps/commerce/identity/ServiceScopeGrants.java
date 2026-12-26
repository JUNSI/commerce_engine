package com.deepcommerce.apps.commerce.identity;

import lombok.Getter;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Set;

/**
 * Defines the scope grants available for SERVICE-kind authentication tokens.
 * Each grant represents a bounded operational capability that a service client may possess.
 */
public final class ServiceScopeGrants {

    private ServiceScopeGrants() {}

    public static final String ORDER_READ = "order:read";
    public static final String ORDER_WRITE = "order:write";
    public static final String CART_READ = "cart:read";
    public static final String CART_WRITE = "cart:write";
    public static final String INVENTORY_READ = "inventory:read";
    public static final String INVENTORY_WRITE = "inventory:write";
    public static final String CUSTOMER_READ = "customer:read";
    public static final String CUSTOMER_WRITE = "customer:write";
    public static final String PAYMENT_READ = "payment:read";
    public static final String PAYMENT_WRITE = "payment:write";
    public static final String EXPORT_SUBMIT = "export:submit";
    public static final String EXPORT_READ = "export:read";
    public static final String SYNC_WRITE = "sync:write";
    public static final String IDENTITY_SYNC = "identity:sync";
    public static final String EVENT_REPLAY = "event:replay";

    /**
     * Predefined role-to-grant mappings for common service personas.
     */
    @Getter
    public enum Role {
        OMS_GATEWAY(Set.of(ORDER_READ, ORDER_WRITE, INVENTORY_READ)),
        PAYMENT_GATEWAY(Set.of(PAYMENT_READ, PAYMENT_WRITE, ORDER_READ)),
        CRM_SYNC(Set.of(CUSTOMER_READ, CUSTOMER_WRITE, ORDER_READ)),
        MARKETPLACE_SYNC(Set.of(SYNC_WRITE, ORDER_READ)),
        IDENTITY_SYNC_WORKER(Set.of(IDENTITY_SYNC)),
        EVENT_REPLAY_WORKER(Set.of(EVENT_REPLAY)),
        EXPORT_WORKER(Set.of(EXPORT_SUBMIT, EXPORT_READ, ORDER_READ, CUSTOMER_READ)),
        READONLY(Set.of(ORDER_READ, CART_READ, INVENTORY_READ, CUSTOMER_READ, PAYMENT_READ));

        private final Set<String> grants;

        Role(Set<String> grants) {
            this.grants = Collections.unmodifiableSet(grants);
        }
    }

    private static final Map<Role, Set<String>> ROLE_GRANTS = new EnumMap<>(Role.class);

    static {
        for (Role role : Role.values()) {
            ROLE_GRANTS.put(role, role.getGrants());
        }
    }

    /**
     * Returns the grant set for a predefined role.
     */
    public static Set<String> grantsFor(Role role) {
        return ROLE_GRANTS.getOrDefault(role, Set.of());
    }

    /**
     * Checks if the given grants collection contains a specific grant.
     */
    public static boolean hasGrant(Set<String> grants, String grant) {
        return grants != null && grants.contains(grant);
    }
}
