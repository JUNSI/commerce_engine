package com.deepcommerce.apps.management.reporting;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.web.server.ResponseStatusException;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class ManagementOrderExportAccessTest {
    private static final String TOKEN = "Bearer synthetic-session";
    private static final String VIEW = "dc:report:view";
    private static final String EXPORT = "dc:report:export";

    private static TransactionScope scope(String tenant) {
        return TransactionScope.builder().tenantId(tenant).maisonId("same-maison")
                .marketId("CN").sellingEntityId("shared-seller").build();
    }

    private static String identity(String tenant, String role) {
        return """
                {"active":true,"sub":"operator","roles":["%s"],"store_scope":["shop"],
                 "channel_scope":["WEB"],"brand_scope":["same-maison"],
                 "active_transaction_scope":{"tenant":"%s","maison":"same-maison",
                 "market":"CN","seller":"shared-seller"}}
                """.formatted(role, tenant);
    }

    @Test
    void eachRequestRequiresTheCurrentVerifiedWorkspaceAndAnIndependentLiveGrant() throws Exception {
        var a = scope("tenant-a");
        var b = scope("tenant-b");
        var body = new AtomicReference<>(identity("tenant-a", "ops_lead"));
        var grants = new AtomicReference<>(Optional.of(new OrderExportReadAssignments.Snapshot(Set.of(
                new OrderExportReadAssignments.Grant("operator", a),
                new OrderExportReadAssignments.Grant("operator", b)))));
        var verifier = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        verifier.createContext("/verify", exchange -> {
            try (exchange) {
                byte[] response = body.get().getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, response.length);
                exchange.getResponseBody().write(response);
            }
        });
        verifier.start();
        try {
            new ApplicationContextRunner().withInitializer(ctx -> ctx.getEnvironment().setActiveProfiles("test"))
                    .withUserConfiguration(ManagementOrderExportAccess.class)
                    .withBean(ObjectMapper.class, () -> new ObjectMapper())
                    .withBean(OrderExportReadAssignments.class, () -> grants::get)
                    .withPropertyValues("ce.management.operator-assignments.order-export.enabled=true",
                            "ce.identity.admin-verifier-url=http://127.0.0.1:" + verifier.getAddress().getPort() + "/verify")
                    .run(ctx -> {
                        var access = ctx.getBean(ManagementOrderExportAccess.class);
                        assertEquals(a, access.requireActiveScope(TOKEN, EXPORT));
                        denied(access, b, EXPORT);
                        body.set(identity("tenant-b", "ops_lead"));
                        denied(access, a, VIEW);
                        assertEquals(b, access.requireActiveScope(TOKEN, VIEW));
                        assertEquals(401, assertThrows(ResponseStatusException.class,
                                () -> access.requireActiveScope(null, VIEW)).getStatusCode().value());
                        body.set(identity("tenant-a", "ops_lead"));
                        assertEquals(a, access.requireActiveScope(TOKEN, EXPORT));

                        body.set(identity("tenant-a", "auditor"));
                        access.authorize(TOKEN, a, EXPORT);
                        body.set(identity("tenant-a", "fraud_analyst"));
                        access.authorize(TOKEN, a, VIEW);
                        denied(access, a, EXPORT);
                        body.set(identity("*", "sys_admin"));
                        denied(access, a, VIEW);
                        body.set(identity("tenant-a", "sys_admin"));
                        denied(access, a, "sc:config:view");
                        grants.set(Optional.of(new OrderExportReadAssignments.Snapshot(Set.of())));
                        denied(access, a, EXPORT);
                        grants.set(Optional.empty());
                        assertTrue(assertThrows(DcException.class,
                                () -> access.requireActiveOperator(TOKEN, EXPORT)).isRetryable());
                    });
        } finally {
            verifier.stop(0);
        }
    }

    private static void denied(ManagementOrderExportAccess access, TransactionScope scope, String permission) {
        assertEquals(DcErrorCode.FORBIDDEN, assertThrows(DcException.class,
                () -> access.authorize(TOKEN, scope, permission)).getErrorCode());
    }

    @Test
    void rejectsIncompleteWildcardPaddedAndOversizedWorkspaceIdentifiers() {
        for (String invalid : new String[]{null, "", " ", "*", " T", "T ", "T\nA", "a".repeat(65)}) {
            assertThrows(IllegalArgumentException.class, () -> scope(invalid));
        }
        assertThrows(IllegalArgumentException.class, () -> TransactionScope.builder().tenantId("only").build());
        assertEquals("tenant-a", scope("tenant-a").getTenantId());
        assertEquals("shared-seller", scope("tenant-a").getSellingEntityId());
    }
}
