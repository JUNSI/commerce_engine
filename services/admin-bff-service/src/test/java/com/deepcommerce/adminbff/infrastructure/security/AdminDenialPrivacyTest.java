package com.deepcommerce.adminbff.infrastructure.security;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.security.permission.RequirePermission;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.method.HandlerMethod;

import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.*;

@ExtendWith(OutputCaptureExtension.class)
class AdminDenialPrivacyTest {
    @AfterEach
    void clear() {
        UserContext.clear();
    }

    @RequirePermission("oc:order:view")
    public void readOrder() {}

    @Test
    void permissionWarningsIdentifyTheHandlerWithoutExposingRequestOrIdentity(CapturedOutput output) throws Exception {
        var handler = new HandlerMethod(this, "readOrder");
        var request = new MockHttpServletRequest("GET", "/admin/api/v1/orders/private-order");
        var interceptor = new PermissionInterceptor();
        UserContext.clear();
        for (int attempt = 0; attempt < 2; attempt++) {
            assertThatThrownBy(() -> interceptor.preHandle(request, new MockHttpServletResponse(), handler))
                    .isInstanceOf(DcException.class);
            UserContext.set(UserContext.builder().userId("private-user").roles(Set.of("private-role")).build());
        }
        assertThat(output.getAll()).contains("anonymous", "insufficient permission", "AdminDenialPrivacyTest.readOrder")
                .doesNotContain("private-order", "private-role", "private-user");
    }

    @Test
    void storeDenialDoesNotEchoRequestedOrAssignedStores(CapturedOutput output) {
        UserContext.set(UserContext.builder().userId("private-user").storeScope(Set.of("private-assigned")).build());
        assertThatThrownBy(() -> new AbacQueryFilter().apply(
                Map.of("storeCode", new String[]{"private-request"}), "oc:order:view"))
                .isInstanceOf(DcException.class).hasMessageNotContaining("private-request");
        assertThat(output.getAll()).contains("store scope").doesNotContain("private-user", "private-assigned", "private-request");
    }

    @Test
    void coveredQueriesRequireExactStoreGrantsEvenForAdministrators() {
        var filter = new AbacQueryFilter();
        UserContext.clear();
        assertThatThrownBy(() -> filter.apply(Map.of(), "oc:order:view")).isInstanceOf(DcException.class);
        var admin = UserContext.builder().userId("operator").roles(Set.of("sys_admin")).build();
        UserContext.set(admin);
        for (Set<String> scope : java.util.List.of(Set.<String>of(), Set.of("*"), Set.of("A", " "))) {
            admin.setStoreScope(scope);
            assertThatThrownBy(() -> filter.apply(Map.of(), "oc:order:view")).isInstanceOf(DcException.class);
        }
        admin.setStoreScope(Set.of("Cafe"));
        for (String[] stores : new String[][]{{}, {null}, {"cafe"}, {"Café"}, {"Cafe", "other"}}) {
            assertThatThrownBy(() -> filter.apply(Map.of("storeCode", stores), "oc:order:view"))
                    .isInstanceOf(DcException.class);
        }
        assertThat(filter.apply(Map.of(), "oc:order:view").get("storeCode")).containsExactly("Cafe");
        assertThatThrownBy(() -> filter.apply(Map.of(), null)).isInstanceOf(DcException.class);
        assertThatThrownBy(() -> filter.apply(Map.of(), " ")).isInstanceOf(DcException.class);
        String[] requested = {"Cafe"};
        var result = filter.apply(Map.of("storeCode", requested), "oc:order:view");
        requested[0] = "other";
        assertThat(result.get("storeCode")).containsExactly("Cafe");
    }

    @Test
    void responseUsesErrorCodeAndNeverReflectsDiagnosticText() {
        var handler = new PermissionExceptionHandler();
        var forbidden = handler.handleDcException(new DcException(DcErrorCode.FORBIDDEN,
                "Authentication required private-store"));
        assertThat(forbidden.getStatusCode().value()).isEqualTo(403);
        assertThat(forbidden.getBody().getMessage()).isEqualTo("Permission denied");
        var missing = handler.handleDcException(new DcException(DcErrorCode.UNAUTHORIZED, "private-user"));
        assertThat(missing.getStatusCode().value()).isEqualTo(401);
        assertThat(missing.getBody().getMessage()).isEqualTo("Authentication required");
    }
}
