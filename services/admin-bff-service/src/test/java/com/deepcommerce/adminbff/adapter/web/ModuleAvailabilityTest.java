package com.deepcommerce.adminbff.adapter.web;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * UI exposure gate: /platform/module-availability must surface the Phase 1/Phase 2
 * module flags (all default false) in both the modules map and the top-level body,
 * without changing the existing approvals/compliance/referentials/saga contract.
 */
class ModuleAvailabilityTest {

    private static final Map<String, String> MODULE_FIELDS = new LinkedHashMap<>();

    static {
        MODULE_FIELDS.put("approvals", "moduleApprovalsEnabled");
        MODULE_FIELDS.put("compliance", "moduleComplianceEnabled");
        MODULE_FIELDS.put("referentials", "moduleReferentialsEnabled");
        MODULE_FIELDS.put("saga", "moduleSagaEnabled");
        MODULE_FIELDS.put("channelsExtended", "moduleChannelsExtendedEnabled");
        MODULE_FIELDS.put("notification", "moduleNotificationEnabled");
        MODULE_FIELDS.put("myaccess", "moduleMyaccessEnabled");
        MODULE_FIELDS.put("socialLogin", "moduleSocialLoginEnabled");
        MODULE_FIELDS.put("customization", "moduleCustomizationEnabled");
        MODULE_FIELDS.put("pspLive", "modulePspLiveEnabled");
        MODULE_FIELDS.put("riskLive", "moduleRiskLiveEnabled");
    }

    private AdminController controllerWithFlags(Map<String, Boolean> flags) {
        AdminController controller = mock(AdminController.class);
        when(controller.moduleAvailability()).thenCallRealMethod();
        MODULE_FIELDS.forEach((module, field) ->
            ReflectionTestUtils.setField(controller, field, flags.getOrDefault(module, false)));
        return controller;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> modules(Map<String, Object> body) {
        return (Map<String, Object>) body.get("modules");
    }

    @Test
    void allModuleFlagsDefaultToFalseInBothPlaces() {
        Map<String, Object> body = controllerWithFlags(Map.of()).moduleAvailability().getData();
        assertEquals(MODULE_FIELDS.keySet(), modules(body).keySet());
        for (String module : MODULE_FIELDS.keySet()) {
            assertEquals(false, modules(body).get(module), "modules." + module);
            assertEquals(false, body.get(module), "body." + module);
        }
    }

    @Test
    void eachNewModuleFlagIsExposedWhenEnabled() {
        for (String module : new String[]{"channelsExtended", "notification", "myaccess",
                "socialLogin", "customization", "pspLive", "riskLive"}) {
            Map<String, Object> body = controllerWithFlags(Map.of(module, true)).moduleAvailability().getData();
            assertEquals(true, modules(body).get(module), "modules." + module);
            assertEquals(true, body.get(module), "body." + module);
            for (String other : MODULE_FIELDS.keySet()) {
                if (!other.equals(module)) {
                    assertEquals(false, modules(body).get(other), "modules." + other);
                    assertEquals(false, body.get(other), "body." + other);
                }
            }
        }
    }

    @Test
    void legacyGovernanceModulesKeepTheirContract() {
        Map<String, Object> body = controllerWithFlags(Map.of(
            "approvals", true, "compliance", true, "referentials", true, "saga", true))
            .moduleAvailability().getData();
        assertEquals(true, modules(body).get("approvals"));
        assertEquals(true, modules(body).get("compliance"));
        assertEquals(true, modules(body).get("referentials"));
        assertEquals(true, modules(body).get("saga"));
        assertEquals(true, body.get("approvals"));
        assertEquals(true, body.get("compliance"));
        assertEquals(true, body.get("referentials"));
        assertEquals(true, body.get("saga"));
        assertEquals(false, body.get("channelsExtended"));
        assertEquals(false, body.get("notification"));
        assertEquals(false, body.get("myaccess"));
        assertEquals(false, body.get("socialLogin"));
        assertEquals(false, body.get("customization"));
        assertEquals(false, body.get("pspLive"));
        assertEquals(false, body.get("riskLive"));
    }
}
