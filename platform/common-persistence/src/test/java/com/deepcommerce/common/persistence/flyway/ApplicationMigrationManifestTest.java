package com.deepcommerce.common.persistence.flyway;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;

import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class ApplicationMigrationManifestTest {
    @Test
    void packagedSingleSourceDeclares57ModulesFourApplicationsFiveRoles() {
        var manifest = new ApplicationMigrationManifest();
        assertEquals(57, manifest.modules().size());
        assertEquals(Set.of("commerce", "payment", "integration", "management"), manifest.applications().keySet());
        assertEquals(5, manifest.applications().values().stream().mapToInt(a -> a.roles().size()).sum());
        assertEquals(20, manifest.application("commerce").domainModules().size());
    }

    @Test
    void commerceApiAndWorkerHaveOneDatabaseOwner() {
        var manifest = new ApplicationMigrationManifest();
        assertEquals("commerce", manifest.ownerForRole("commerce-api"));
        assertEquals("commerce", manifest.ownerForRole("commerce-worker"));
        assertEquals("commerce", manifest.ownerForModule("store-service").orElseThrow());
        assertEquals("commerce", manifest.ownerForModule("order-service").orElseThrow());
        assertEquals("commerce", manifest.ownerForModule("bff-web").orElseThrow());
    }

    @Test
    void paymentTransportAndManagementFollowApprovedOwningSource() {
        var manifest = new ApplicationMigrationManifest();
        assertEquals("payment", manifest.ownerForModule("pay-wechat-adapter").orElseThrow());
        assertEquals("payment", manifest.ownerForModule("payment-service").orElseThrow());
        assertEquals("integration", manifest.ownerForModule("oms-sap-adapter").orElseThrow());
        assertEquals("management", manifest.ownerForModule("configuration-service").orElseThrow());
        assertEquals("management", manifest.ownerForModule("admin-bff-service").orElseThrow());
    }

    @Test
    void sharedIdentityAndAdapterLibrariesHaveNoIndependentDatabase() {
        var manifest = new ApplicationMigrationManifest();
        assertTrue(manifest.ownerForModule("auth-forwarder-service").isEmpty());
        assertTrue(manifest.ownerForModule("adapter-framework").isEmpty());
        assertTrue(manifest.ownerForModule("common-persistence").isEmpty());
        assertTrue(manifest.ownerForModule("contracts-java").isEmpty());
    }

    @Test
    void incompleteProductionSchemasRejectBeforeConnectionAndCoveredSchemasAreReady() {
        var manifest = new ApplicationMigrationManifest();
        AtomicInteger connectionAttempts = new AtomicInteger();
        for (String application : Set.of("integration", "management")) {
            var failure = assertThrows(IllegalStateException.class, () -> manifest.withReadyApplication(application, () -> {
                connectionAttempts.incrementAndGet();
                throw new AssertionError("Unready application attempted to construct a connection/configuration");
            }));
            assertTrue(failure.getMessage().contains("not ready"));
            assertFalse(manifest.missingMigrationModules(application).isEmpty());
        }
        assertEquals(0, connectionAttempts.get());
        assertTrue(manifest.missingMigrationModules("commerce").isEmpty());
        assertTrue(manifest.missingMigrationModules("payment").isEmpty());
        assertDoesNotThrow(() -> manifest.requireRuntimeReady("commerce"));
        assertDoesNotThrow(() -> manifest.requireRuntimeReady("payment"));
    }

    @Test
    void aNewRequiredCommerceModuleStillBlocksBeforeConnection() throws Exception {
        var manifest = from(source().replace("        - inventory-service", "        - unimplemented-domain"));
        assertTrue(manifest.missingMigrationModules("commerce").contains("unimplemented-domain"));
        assertThrows(IllegalStateException.class, () -> manifest.withReadyApplication("commerce", () -> {
            throw new AssertionError("Unimplemented domain reached configuration/connection construction");
        }));
    }

    @Test
    void serviceNamesAndUnknownRolesCannotGrantApplicationOwnership() {
        var manifest = new ApplicationMigrationManifest();
        assertThrows(IllegalArgumentException.class, () -> manifest.application("order-service"));
        assertThrows(IllegalArgumentException.class, () -> manifest.ownerForRole("order-service"));
        assertThrows(IllegalArgumentException.class, () -> manifest.ownerForModule("unknown-source"));
    }

    @Test
    void sourceMustBeConfirmedAndCannotAddAnUnrecognizedApplication() throws Exception {
        String source = source();
        assertThrows(IllegalStateException.class, () -> from(source.replace("status: confirmed-architecture-implementation-map", "status: pending")));
        assertThrows(IllegalStateException.class, () -> from(source.replace("  shared_code_modules:", "    shadow: {database_owner: shadow}\n  shared_code_modules:")));
    }

    @Test
    void duplicateOrSharedDomainOwnershipIsRejected() throws Exception {
        String source = source();
        assertThrows(IllegalStateException.class, () -> from(source.replace("domain_modules: [payment-service]", "domain_modules: [payment-service, order-service]")));
        assertThrows(IllegalStateException.class, () -> from(source.replace("shared_code_modules: [auth-forwarder-service, adapter-framework]", "shared_code_modules: [auth-forwarder-service, adapter-framework, order-service]")));
    }

    private static ApplicationMigrationManifest from(String yaml) {
        return new ApplicationMigrationManifest(new ByteArrayResource(yaml.getBytes(StandardCharsets.UTF_8)));
    }

    private static String source() throws Exception {
        try (var stream = new ClassPathResource(ApplicationMigrationManifest.SOURCE).getInputStream()) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
