package com.deepcommerce.adminbff.application;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ServiceRegistryServiceTest {

    private static final String VALID_YAML = """
            services:
              - {name: order, displayName: 订单服务, category: core}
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
        assertEquals(1, service.listServicesMeta().size());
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
}
