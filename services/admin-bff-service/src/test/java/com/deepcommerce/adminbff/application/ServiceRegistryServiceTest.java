package com.deepcommerce.adminbff.application;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ServiceRegistryServiceTest {

    private static final String VALID_YAML = """
            services:
              - {name: order, displayName: 订单服务, category: core}
              - {name: bff, displayName: BFF, category: bff}
            dependencies:
              - {type: sync-query, caller: bff, callee: order, interface: GET /orders}
            """;

    @TempDir
    Path tempDir;

    private ServiceRegistryService serviceFor(Path repoRoot, String configuredPath) {
        ServiceRegistryService service = new ServiceRegistryService();
        ReflectionTestUtils.setField(service, "registryPath", configuredPath);
        ReflectionTestUtils.setField(service, "configuredRepoRoot", repoRoot.toString());
        service.init();
        return service;
    }

    @Test
    void resolvesRelativePathAgainstRepositoryRootNotProcessCwd() throws Exception {
        Path contracts = Files.createDirectories(tempDir.resolve("contracts"));
        Files.writeString(contracts.resolve("dependencies.yaml"), VALID_YAML);
        Files.writeString(tempDir.resolve("pom.xml"), "<project/>");

        ServiceRegistryService service = serviceFor(tempDir, "contracts/dependencies.yaml");

        assertTrue(service.isAvailable());
        assertEquals("contracts/dependencies.yaml", service.getRegistryDisplayPath());
        assertFalse(service.getRegistryPath().startsWith("/"), "API must not expose absolute host path");
        assertEquals(1, service.listDependencies().size());
        assertEquals(2, service.listServicesMeta().size());
        assertTrue(service.listAllServices().contains("order"));
        assertEquals(VALID_YAML, service.getRawYaml());
    }

    @Test
    void defaultConfigurationResolvesInsideRealRepository() {
        ServiceRegistryService service = new ServiceRegistryService();
        ReflectionTestUtils.setField(service, "registryPath", "contracts/dependencies.yaml");
        ReflectionTestUtils.setField(service, "configuredRepoRoot", "");
        service.init();

        assertTrue(service.isAvailable(), "default repository path should resolve to repo-root contracts/dependencies.yaml");
        assertEquals("contracts/dependencies.yaml", service.getRegistryDisplayPath());
        assertTrue(service.listAllServices().size() > 20);
        assertTrue(service.listDependencies().size() > 50);
        assertEquals(List.of(), service.validateYamlReport(service.getRawYaml()));
    }

    @Test
    void bundledClasspathRegistryProvidesReadOnlyKubernetesFallback() throws Exception {
        Path emptyWorkspace = Files.createTempDirectory(tempDir, "bundled-fallback");
        ServiceRegistryService service = serviceFor(emptyWorkspace, "contracts/dependencies.yaml");

        assertTrue(service.isAvailable(), "bundled contracts/dependencies.yaml should be available on classpath");
        assertTrue(service.isReadOnly(), "bundled metadata must be read-only in Kubernetes images");
        assertTrue(service.getRawYaml().contains("dependencies:"));
        assertTrue(service.listServicesMeta().size() >= 14);
        assertTrue(service.listBackups().isEmpty());
        assertThrows(ServiceRegistryUnavailableException.class, () -> service.saveRawYaml(VALID_YAML));
        assertNull(service.lastModifiedMillis());
    }

    @Test
    void missingFileFailsReadablyWithoutAbsoluteHostPath() {
        ServiceRegistryService service = serviceFor(tempDir, "contracts/missing.yaml");
        assertFalse(service.isAvailable());
        ServiceRegistryUnavailableException ex = assertThrows(ServiceRegistryUnavailableException.class, service::getRawYaml);
        assertTrue(ex.getMessage().contains("contracts/missing.yaml"));
        assertFalse(ex.getMessage().contains(tempDir.toString()), ex.getMessage());
        assertThrows(ServiceRegistryUnavailableException.class, service::listDependencies);
    }

    @Test
    void relativeTraversalOutsideRepositoryIsRejected() {
        ServiceRegistryService service = serviceFor(tempDir, "../outside.yaml");
        assertFalse(service.isAvailable());
        ServiceRegistryUnavailableException ex = assertThrows(ServiceRegistryUnavailableException.class, service::getRawYaml);
        assertTrue(ex.getMessage().contains("escapes the repository root"));
        assertFalse(ex.getMessage().contains(tempDir.toString()));
    }

    @Test
    void saveWritesIntendedFileWithBackupAndValidatesBackupNames() throws Exception {
        Path contracts = Files.createDirectories(tempDir.resolve("contracts"));
        Path registry = contracts.resolve("dependencies.yaml");
        Files.writeString(registry, VALID_YAML);
        Files.writeString(tempDir.resolve("pom.xml"), "<project/>");
        ServiceRegistryService service = serviceFor(tempDir, "contracts/dependencies.yaml");

        String updated = """
                services:
                  - {name: order, displayName: 订单服务, category: core}
                  - {name: bff, displayName: BFF, category: bff}
                  - {name: payment, displayName: 支付服务, category: core}
                dependencies:
                  - {type: sync-query, caller: bff, callee: order, interface: GET /orders}
                  - {type: sync-query, caller: bff, callee: payment, interface: POST /payments}
                """;
        service.saveRawYaml(updated);

        assertEquals(updated, Files.readString(registry));
        assertTrue(service.listBackups().size() >= 1);
        String initialBackup = (String) service.listBackups().get(0).get("fileName");
        assertTrue(Files.readString(contracts.resolve(initialBackup)).equals(VALID_YAML));
        // Validation still applies to new content.
        assertThrows(IllegalArgumentException.class, () -> service.saveRawYaml("dependencies: not-a-list"));

        service.saveRawYaml(VALID_YAML);
        String updatedBackup = service.listBackups().stream()
                .map(b -> (String) b.get("fileName"))
                .filter(name -> {
                    try {
                        return updated.equals(Files.readString(contracts.resolve(name)));
                    } catch (Exception e) {
                        return false;
                    }
                })
                .findFirst().orElseThrow();
        service.restoreBackup(updatedBackup);
        assertEquals(updated, Files.readString(registry));

        assertThrows(IllegalArgumentException.class, () -> service.restoreBackup("../etc/passwd"));
        assertThrows(IllegalArgumentException.class, () -> service.restoreBackup("other.yaml.backup.1"));
    }

    @Test
    void saveFailsReadableWhenFileMissing() {
        ServiceRegistryService service = serviceFor(tempDir, "contracts/missing.yaml");
        assertThrows(ServiceRegistryUnavailableException.class, () -> service.saveRawYaml(VALID_YAML));
    }

    @Test
    void metadataResolutionIsExactOrServiceAliasNeverPrefixFuzzy() throws Exception {
        Path contracts = Files.createDirectories(tempDir.resolve("contracts"));
        Files.writeString(contracts.resolve("dependencies.yaml"), """
                services:
                  - {name: store, displayName: Store Service, category: core}
                  - {name: store-consumer, displayName: Store Consumer, category: consumer}
                dependencies: []
                """);
        Files.writeString(tempDir.resolve("pom.xml"), "<project/>");
        ServiceRegistryService service = serviceFor(tempDir, "contracts/dependencies.yaml");

        assertEquals("Store Consumer", service.getServiceMeta("store-consumer").get("displayName"));
        assertEquals("Store Consumer", service.getServiceMeta("store-consumer-service").get("displayName"));
        assertEquals("Store Service", service.getServiceMeta("store-service").get("displayName"));
        assertNull(service.getServiceMeta("catalog-consumer"));
    }

    @Test
    void validationRejectsCrossReferenceErrorsUnsafeYamlAndDuplicates() {
        Path contracts;
        try {
            contracts = Files.createDirectories(tempDir.resolve("contracts"));
            Files.writeString(contracts.resolve("dependencies.yaml"), VALID_YAML);
            Files.writeString(tempDir.resolve("pom.xml"), "<project/>");
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        ServiceRegistryService service = serviceFor(tempDir, "contracts/dependencies.yaml");

        String unknownRef = """
                services:
                  - {name: order, displayName: Order, category: core}
                dependencies:
                  - {type: sync-query, caller: ghost, callee: order, interface: GET /x}
                """;
        assertFalse(service.validateYamlReport(unknownRef).isEmpty());

        String duplicate = """
                services:
                  - {name: order, displayName: Order, category: core}
                  - {name: order-service, displayName: Order Again, category: core}
                dependencies:
                  - {type: sync-query, caller: order, callee: order, interface: GET /x}
                """;
        assertTrue(service.validateYamlReport(duplicate).stream().anyMatch(e -> e.contains("duplicate service")));

        String malicious = "a: &a [*a]\n";
        assertFalse(service.validateYamlReport(malicious).isEmpty());
    }

    @Test
    void detailResolvesServiceAliasAndDependencyRelations() throws Exception {
        Path contracts = Files.createDirectories(tempDir.resolve("contracts"));
        Files.writeString(contracts.resolve("dependencies.yaml"), """
                services:
                  - {name: order, displayName: Order, category: core}
                  - {name: bff-web, displayName: Web BFF, category: bff}
                dependencies:
                  - {type: sync-query, caller: bff-web, callee: order, interface: GET /orders}
                """);
        Files.writeString(tempDir.resolve("pom.xml"), "<project/>");
        ServiceRegistryService service = serviceFor(tempDir, "contracts/dependencies.yaml");

        Map<String, Object> detail = service.getServiceDetail("order-service");
        assertEquals(1, detail.get("incomingDependencies"));
        assertEquals(List.of("GET /orders"), List.copyOf((java.util.Set<?>) detail.get("interfaces")));
        assertEquals("Order", service.getServiceMeta("order-service").get("displayName"));
    }
}
