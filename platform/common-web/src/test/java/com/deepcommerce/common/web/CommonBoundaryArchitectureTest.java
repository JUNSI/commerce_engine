package com.deepcommerce.common.web;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * Fixes the platform/common-* dependency direction: shared platform code may depend on
 * platform libraries and Spring/Jackson, never on domain services, runtimes or BFF code.
 */
class CommonBoundaryArchitectureTest {

    private static JavaClasses commonClasses;

    @BeforeAll
    static void importCommonClasses() {
        commonClasses = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.deepcommerce.common");
    }

    @Test
    void commonModulesDoNotDependOnBusinessServicesOrRuntimes() {
        noClasses()
            .that().resideInAPackage("com.deepcommerce.common..")
            .should().dependOnClassesThat().resideInAnyPackage(
                "com.deepcommerce.order..",
                "com.deepcommerce.cart..",
                "com.deepcommerce.payment..",
                "com.deepcommerce.configuration..",
                "com.deepcommerce.adapterframework..",
                "com.deepcommerce.apps..",
                "com.deepcommerce.adminbff.."
            )
            .check(commonClasses);
    }

    @Test
    void commonModulesDoNotUseLegacyProtoPackages() {
        noClasses()
            .that().resideInAPackage("com.deepcommerce.common..")
            .should().dependOnClassesThat().resideInAnyPackage("com.deepcommerce.proto..")
            .check(commonClasses);
    }
}
