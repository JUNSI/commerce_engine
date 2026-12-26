package com.deepcommerce.contracts;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Fixes the platform dependency direction: platform/common-* modules must not depend on
 * deployable services, runtimes, adapters or BFF artifacts.
 */
class PlatformDependencyDirectionTest {

    private static final List<String> FORBIDDEN_ARTIFACTS = List.of(
        "order-service", "cart-service", "payment-service", "configuration-service",
        "catalog-service", "customer-service", "inventory-service", "campaign-service",
        "admin-bff-service", "admin-domain-service", "adapter-framework",
        "commerce-runtime", "payment-runtime", "integration-runtime", "management-runtime"
    );

    @Test
    void platformModulesDoNotDependOnDeployableApplications() throws IOException {
        Path repoRoot = Path.of("../..").normalize();
        List<String> violations = new ArrayList<>();
        for (Path pom : findPlatformPoms(repoRoot)) {
            String content = Files.readString(pom);
            Matcher matcher = Pattern.compile("<artifactId>([^<]+)</artifactId>").matcher(content);
            while (matcher.find()) {
                String artifact = matcher.group(1).trim();
                if (FORBIDDEN_ARTIFACTS.contains(artifact)) {
                    violations.add(repoRoot.relativize(pom) + " -> " + artifact);
                }
            }
        }
        assertTrue(violations.isEmpty(), "Platform modules depend on deployable applications: " + violations);
    }

    private static List<Path> findPlatformPoms(Path repoRoot) throws IOException {
        Path platform = repoRoot.resolve("platform");
        if (!Files.exists(platform)) {
            return List.of();
        }
        try (var stream = Files.walk(platform)) {
            return stream.filter(p -> p.getFileName().toString().equals("pom.xml")).toList();
        }
    }
}
