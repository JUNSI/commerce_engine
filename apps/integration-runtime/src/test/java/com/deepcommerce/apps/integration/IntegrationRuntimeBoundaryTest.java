package com.deepcommerce.apps.integration;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Architecture boundary gate for the Runtime modular monolith (ArchUnit):
 * runtime application classes must not depend on foreign domain/runtime packages or
 * legacy deployable artifacts, and must not directly reference foreign entities/repositories.
 */
class IntegrationRuntimeBoundaryTest {

    private static final List<String> FORBIDDEN_PACKAGES = List.of(
            "com.deepcommerce.order..",
            "com.deepcommerce.cart..",
            "com.deepcommerce.payment..",
            "com.deepcommerce.configuration..",
            "com.deepcommerce.apps.commerce..",
            "com.deepcommerce.apps.payment..",
            "com.deepcommerce.apps.management.."
    );

    private static final List<String> FORBIDDEN_ARTIFACTS = List.of(
            "order-service",
            "cart-service",
            "payment-service",
            "configuration-service",
            "admin-bff-service",
            "admin-domain-service",
            "commerce-runtime",
            "payment-runtime",
            "management-runtime"
    );

    private static JavaClasses runtimeClasses;

    @BeforeAll
    static void importRuntimeClasses() {
        runtimeClasses = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.deepcommerce.apps.integration");
    }

    @Test
    void runtimeSourceDoesNotDependOnOtherBusinessDomains() {
        noClasses()
            .that().resideInAPackage("com.deepcommerce.apps.integration..")
            .should().dependOnClassesThat().resideInAnyPackage(
                FORBIDDEN_PACKAGES.toArray(String[]::new))
            .check(runtimeClasses);
    }

    @Test
    void runtimeDoesNotDirectlyReferenceForeignDomainEntitiesOrRepositories() {
        List<String> foreignPersistencePackages = new ArrayList<>();
        for (String forbidden : FORBIDDEN_PACKAGES) {
            String base = forbidden.endsWith("..") ? forbidden.substring(0, forbidden.length() - 2) : forbidden;
            foreignPersistencePackages.add(base + ".domain.entity..");
            foreignPersistencePackages.add(base + ".domain.repository..");
            foreignPersistencePackages.add(base + ".domain.repository");
        }
        noClasses()
            .that().resideInAPackage("com.deepcommerce.apps.integration..")
            .should().dependOnClassesThat().resideInAnyPackage(
                foreignPersistencePackages.toArray(String[]::new))
            .check(runtimeClasses);
    }

    @Test
    void runtimePomDoesNotIncludeLegacyDeployableArtifacts() throws IOException {
        String pom = Files.readString(Path.of("pom.xml"));
        List<String> violations = new ArrayList<>();
        Matcher matcher = Pattern.compile("<artifactId>([^<]+)</artifactId>").matcher(pom);
        while (matcher.find()) {
            String artifact = matcher.group(1).trim();
            if (FORBIDDEN_ARTIFACTS.contains(artifact)) {
                violations.add(artifact);
            }
        }
        assertTrue(violations.isEmpty(), "Forbidden legacy artifacts in pom: " + violations);
    }
}
