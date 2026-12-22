package com.deepcommerce.contracts;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Enforces active/legacy OpenAPI partition, standard error model and compatibility matrix.
 */
class OpenApiContractPartitionTest {

    private static final Path REPO_ROOT = Path.of("../..").normalize();
    private static final Path OPENAPI = REPO_ROOT.resolve("contracts/openapi");
    private static final List<String> EXPECTED_ACTIVE = List.of(
        "admin-bff.yaml", "cart.yaml", "configuration.yaml", "inventory.yaml",
        "order.yaml", "payment.yaml", "runtime-s0.yaml"
    );

    @Test
    void rootContainsOnlySharedAndManifestFiles() throws IOException {
        try (Stream<Path> stream = Files.list(OPENAPI)) {
            List<String> rootYaml = stream
                .filter(Files::isRegularFile)
                .map(p -> p.getFileName().toString())
                .filter(name -> name.endsWith(".yaml"))
                .sorted()
                .toList();
            assertEquals(List.of("_common.yaml", "contracts-manifest.yaml"), rootYaml);
        }
    }

    @Test
    void activeAndLegacySpecsAreClassifiedAndTagged() throws IOException {
        List<Path> active = listYaml(OPENAPI.resolve("active"));
        List<Path> legacy = listYaml(OPENAPI.resolve("legacy"));
        assertEquals(EXPECTED_ACTIVE, active.stream().map(p -> p.getFileName().toString()).sorted().toList());
        assertTrue(legacy.size() >= 20, "expected legacy specs to be archived under legacy/");
        for (Path spec : active) {
            String text = Files.readString(spec);
            assertTrue(text.contains("x-ce-lifecycle: active"), spec + " missing active lifecycle tag");
            assertTrue(text.contains("x-ce-owner-runtime:"), spec + " missing owner runtime tag");
        }
        for (Path spec : legacy) {
            assertTrue(Files.readString(spec).contains("x-ce-lifecycle: legacy"), spec + " missing legacy lifecycle tag");
        }
        String manifest = Files.readString(OPENAPI.resolve("contracts-manifest.yaml"));
        for (Path spec : active) {
            assertTrue(manifest.contains("active/" + spec.getFileName()), "manifest missing active/" + spec.getFileName());
        }
        for (Path spec : legacy) {
            assertTrue(manifest.contains("legacy/" + spec.getFileName()), "manifest missing legacy/" + spec.getFileName());
        }
    }

    @Test
    void sharedErrorModelAndCompatibilityMatrixArePresent() throws IOException {
        String common = Files.readString(OPENAPI.resolve("_common.yaml"));
        assertTrue(common.contains("    Result:"));
        assertTrue(common.contains("    Error:"));
        assertTrue(common.contains("    FieldError:"));
        assertTrue(common.contains("traceId:"));
        String matrix = Files.readString(OPENAPI.resolve("COMPATIBILITY_MATRIX.md"));
        for (String active : EXPECTED_ACTIVE) {
            assertTrue(matrix.contains("active/" + active), "compatibility matrix missing active/" + active);
        }
        assertTrue(Files.exists(REPO_ROOT.resolve("admin-console/src/generated/runtimeContracts.ts")));
    }

    private static List<Path> listYaml(Path dir) throws IOException {
        assertTrue(Files.isDirectory(dir), "missing directory " + dir);
        try (Stream<Path> stream = Files.list(dir)) {
            return stream.filter(p -> p.getFileName().toString().endsWith(".yaml")).sorted().toList();
        }
    }
}
