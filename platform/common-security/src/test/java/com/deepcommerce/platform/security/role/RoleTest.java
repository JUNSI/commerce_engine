package com.deepcommerce.platform.security.role;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RoleTest {

    @Test
    void sysAdminHasAllPermissions() {
        assertTrue(Role.SYS_ADMIN.hasPermission("oc:order:view"));
        assertTrue(Role.SYS_ADMIN.hasPermission("anything"));
    }

    @Test
    void opsHasOrderView() {
        assertTrue(Role.OPS.hasPermission("oc:order:view"));
        assertTrue(Role.OPS.hasPermission("oc:order:handle"));
    }

    @Test
    void opsDoesNotHaveRefund() {
        assertFalse(Role.OPS.hasPermission("oc:payment:refund"));
    }

    @Test
    void auditorIsReadOnly() {
        assertTrue(Role.AUDITOR.hasPermission("oc:order:view"));
        assertFalse(Role.AUDITOR.hasPermission("oc:order:handle"));
    }

    @Test
    void csExtRestricted() {
        assertTrue(Role.CS_EXT.hasPermission("oc:order:view"));
        assertFalse(Role.CS_EXT.hasPermission("oc:customer:mask"));
    }

    @Test
    void fromKeyCaseInsensitive() {
        assertEquals(Role.OPS, Role.fromKey("OPS"));
        assertEquals(Role.OPS_LEAD, Role.fromKey("ops_lead"));
        assertNull(Role.fromKey("nonexistent"));
    }
}
