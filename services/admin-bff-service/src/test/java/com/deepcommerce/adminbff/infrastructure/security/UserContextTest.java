package com.deepcommerce.adminbff.infrastructure.security;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class UserContextTest {

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    void hasPermissionViaRole() {
        UserContext ctx = UserContext.builder()
                .userId("u1")
                .roles(Set.of("ops"))
                .build();
        UserContext.set(ctx);
        assertTrue(UserContext.get().hasPermission("oc:order:view"));
        assertFalse(UserContext.get().hasPermission("oc:payment:refund"));
    }

    @Test
    void sysAdminHasAnyPermission() {
        UserContext ctx = UserContext.builder()
                .userId("admin")
                .roles(Set.of("sys_admin"))
                .build();
        UserContext.set(ctx);
        assertTrue(UserContext.get().hasPermission("any:permission"));
    }

    @Test
    void anonymousHasNoPermission() {
        UserContext.set(UserContext.builder().roles(Set.of()).build());
        assertFalse(UserContext.get().hasPermission("oc:order:view"));
    }

    @Test
    void hasRoleCheck() {
        UserContext ctx = UserContext.builder()
                .roles(Set.of("ops_lead", "cs"))
                .build();
        assertTrue(ctx.hasRole("ops_lead"));
        assertTrue(ctx.hasRole("cs"));
        assertFalse(ctx.hasRole("sys_admin"));
    }
}
