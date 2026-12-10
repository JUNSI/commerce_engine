package com.deepcommerce.contracts;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ProtoCompatibilityCheckerTest {

    @Test
    void isCanonicalPackage_validCases() {
        assertTrue(ProtoCompatibilityChecker.isCanonicalPackage("com.deepcommerce.order.v1.Order"));
        assertTrue(ProtoCompatibilityChecker.isCanonicalPackage("com.deepcommerce.customer.v1.Customer"));
        assertTrue(ProtoCompatibilityChecker.isCanonicalPackage("com.deepcommerce.payment.v1.PaymentRequest"));
    }

    @Test
    void isCanonicalPackage_invalidCases() {
        assertFalse(ProtoCompatibilityChecker.isCanonicalPackage("com.deepcommerce.proto.order.Order"));
        assertFalse(ProtoCompatibilityChecker.isCanonicalPackage("com.deepcommerce.order.Order"));
        assertFalse(ProtoCompatibilityChecker.isCanonicalPackage("java.lang.String"));
    }

    @Test
    void requireCanonical_throwsOnLegacy() {
        IllegalArgumentException ex = assertThrows(
            IllegalArgumentException.class,
            () -> ProtoCompatibilityChecker.requireCanonical("com.deepcommerce.proto.order.Order")
        );
        assertTrue(ex.getMessage().contains("does not follow canonical naming"));
    }

    @Test
    void requireCanonical_passesOnCanonical() {
        assertDoesNotThrow(
            () -> ProtoCompatibilityChecker.requireCanonical("com.deepcommerce.order.v1.Order")
        );
    }
}
