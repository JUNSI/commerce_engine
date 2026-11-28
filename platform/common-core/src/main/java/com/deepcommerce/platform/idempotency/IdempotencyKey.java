package com.deepcommerce.platform.idempotency;

import java.util.UUID;

public class IdempotencyKey {
    public static String generate() {
        return UUID.randomUUID().toString();
    }

    public static boolean isValid(String key) {
        return key != null && !key.isBlank();
    }
}
