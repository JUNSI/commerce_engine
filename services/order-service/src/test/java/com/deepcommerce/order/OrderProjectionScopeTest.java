package com.deepcommerce.order;

import com.deepcommerce.order.infrastructure.event.OrderProjectionSnapshot;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class OrderProjectionScopeTest {
    private static OrderProjectionSnapshot snapshot(String tenant, String maison, String market, String seller) {
        return new OrderProjectionSnapshot(1, 0, tenant, maison, market, seller, "N1", "WEB", "DRAFT", "v".repeat(128));
    }

    @Test
    void projectionUsesExactOwnershipIdentifiersWithoutShorteningReleaseIds() {
        String max = "𠀀".repeat(64);
        var valid = snapshot(max, max, max, max);
        assertEquals(max, valid.tenantId());
        assertEquals(128, valid.releaseId().length());
        assertEquals("default", snapshot("T", "default", "CN", "S").maisonId());
        assertThrows(IllegalArgumentException.class, () -> snapshot("default", "M", "CN", "S"));
        for (String invalid : new String[]{null, "", "*", "A*B", " A", "A ", "A\nB", "x".repeat(65), max + "x", "\uD800"}) {
            assertThrows(IllegalArgumentException.class, () -> snapshot(invalid, "M", "CN", "S"));
            assertThrows(IllegalArgumentException.class, () -> snapshot("T", invalid, "CN", "S"));
            assertThrows(IllegalArgumentException.class, () -> snapshot("T", "M", invalid, "S"));
            assertThrows(IllegalArgumentException.class, () -> snapshot("T", "M", "CN", invalid));
        }
    }
}
