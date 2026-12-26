package com.deepcommerce.adminbff.domain.adapter;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AuthConfigEncryptorTest {

    @AfterEach
    void cleanup() {
        System.clearProperty("ce.auth.config.key");
    }

    @Test
    void encryptsAndDecryptsWithConfiguredKey() {
        System.setProperty("ce.auth.config.key", "unit-test-secret-key");
        String encrypted = AuthConfigEncryptor.encrypt("adapter-secret");
        assertNotEquals("adapter-secret", encrypted);
        assertEquals("adapter-secret", AuthConfigEncryptor.decrypt(encrypted));
        assertNull(AuthConfigEncryptor.encrypt(null));
    }

    @Test
    void refusesToEncryptWithoutConfiguredKey() {
        System.clearProperty("ce.auth.config.key");
        assertThrows(IllegalStateException.class, () -> AuthConfigEncryptor.encrypt("secret"));
    }
}
