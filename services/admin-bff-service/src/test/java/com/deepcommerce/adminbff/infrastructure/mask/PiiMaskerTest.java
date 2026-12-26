package com.deepcommerce.adminbff.infrastructure.mask;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class PiiMaskerTest {

    private final PiiMasker masker = new PiiMasker();

    @Test
    @SuppressWarnings("unchecked")
    void masksNestedPiiKeysAndTextualValues() {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("name", "Client");
        row.put("phone", "13800001234");
        row.put("mobile", "13912345678");
        row.put("email", "alice@example.com");
        row.put("idCard", "110101199003071234");
        row.put("note", "contact 13800001234 or bob@example.com id 110101199003071234");
        row.put("items", List.of(Map.of("email", "nested@example.com")));
        Object masked = masker.maskRecursive(Map.of("data", List.of(row)));
        String json = String.valueOf(masked);
        assertFalse(json.contains("13800001234"), json);
        assertFalse(json.contains("13912345678"), json);
        assertFalse(json.contains("alice@example.com"), json);
        assertFalse(json.contains("110101199003071234"), json);
        assertFalse(json.contains("bob@example.com"), json);
        assertFalse(json.contains("nested@example.com"), json);
        assertTrue(json.contains("****"), json);
    }

    @Test
    void leavesNonPiiValuesUntouched() {
        assertEquals("ORD-20261225", masker.maskRecursive("ORD-20261225"));
        assertEquals(123, masker.maskRecursive(123));
    }
}
