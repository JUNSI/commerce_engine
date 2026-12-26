package com.deepcommerce.platform.pii;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PiiCryptoTest {

    @AfterEach
    void clear() {
        PiiCrypto.configure(null, null);
    }

    @Test
    void encryptsDecryptsAndSupportsKeyRotationAndTokenization() {
        PiiCrypto.configure("0123456789abcdef0123456789abcdef", null);
        String encrypted = PiiCrypto.encrypt("13800001234");
        assertTrue(PiiCrypto.isEncrypted(encrypted));
        assertFalse(encrypted.contains("13800001234"));
        assertEquals("13800001234", PiiCrypto.decrypt(encrypted));
        assertEquals(encrypted, PiiCrypto.encrypt(encrypted), "already encrypted values must not be double-encrypted");

        PiiCrypto.configure("fedcba9876543210fedcba9876543210", "0123456789abcdef0123456789abcdef");
        assertEquals("13800001234", PiiCrypto.decrypt(encrypted));
        String reEncrypted = PiiCrypto.encrypt("13800001234");
        assertNotEquals(encrypted, reEncrypted);

        String token1 = PiiCrypto.tokenize("13800001234");
        String token2 = PiiCrypto.tokenize("13800001234");
        assertTrue(token1.startsWith(PiiCrypto.TOKEN_PREFIX));
        assertEquals(token1, token2);
        assertFalse(token1.contains("13800001234"));
        assertNotEquals(token1, PiiCrypto.tokenize("13800001235"));
    }

    @Test
    void failsClosedWithoutKey() {
        PiiCrypto.configure(null, null);
        assertFalse(PiiCrypto.isConfigured());
        assertThrows(IllegalStateException.class, () -> PiiCrypto.encrypt("secret"));
        assertThrows(IllegalStateException.class, () -> PiiCrypto.decrypt("enc:v1:abcdef"));
    }
}
