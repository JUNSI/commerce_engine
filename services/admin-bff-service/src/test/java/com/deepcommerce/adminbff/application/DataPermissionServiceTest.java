package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.infrastructure.security.AbacQueryFilter;
import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import com.deepcommerce.platform.error.DcException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class DataPermissionServiceTest {

    @AfterEach
    void clear() {
        UserContext.clear();
    }

    private void scopedUser() {
        UserContext.set(UserContext.builder()
            .userId("u1").username("u1").roles(Set.of("ops"))
            .tenantId("maison-a").maisonId("maison-a")
            .storeScope(Set.of("STORE-1"))
            .channelScope(Set.of("WEB"))
            .sellingEntityScope(Set.of("SE-CN"))
            .regionScope(Set.of("CN-EAST"))
            .fieldScope(Set.of("phone"))
            .mfaAuthenticated(false)
            .build());
    }

    @Test
    void enforcesStoreChannelSellingEntityRegionAndFieldScope() {
        scopedUser();
        DataPermissionService service = new DataPermissionService();
        assertTrue(service.canAccessStore("STORE-1"));
        assertFalse(service.canAccessStore("STORE-2"));
        assertTrue(service.canAccessChannel("WEB"));
        assertFalse(service.canAccessChannel("RETAIL"));
        assertTrue(service.canAccessSellingEntity("SE-CN"));
        assertFalse(service.canAccessSellingEntity("SE-OTHER"));
        assertTrue(service.canAccessRegion("CN-EAST"));
        assertFalse(service.canAccessRegion("CN-WEST"));
        assertTrue(service.canViewField("phone"));
        assertFalse(service.canViewField("email"));

        List<String> rows = List.of("STORE-1", "STORE-2");
        assertEquals(List.of("STORE-1"), service.filterByStore(rows, s -> s));
        assertEquals(List.of("SE-CN"), service.filterBySellingEntity(List.of("SE-CN", "SE-OTHER"), s -> s));
        assertEquals(List.of("CN-EAST"), service.filterByRegion(List.of("CN-EAST", "CN-WEST"), s -> s));
    }

    @Test
    void abacFilterRejectsOutOfScopeQueryAndInjectsRestrictedScope() {
        scopedUser();
        AbacQueryFilter filter = new AbacQueryFilter();
        assertThrows(DcException.class,
            () -> filter.apply(Map.of("storeCode", new String[]{"STORE-2"}), "oc:order:view"));
        assertThrows(DcException.class,
            () -> filter.apply(Map.of("sellingEntityId", new String[]{"SE-OTHER"}), "oc:order:view"));
        Map<String, String[]> injected = filter.apply(Map.of(), "oc:order:view");
        assertArrayEquals(new String[]{"STORE-1"}, injected.get("storeCode"));
        assertArrayEquals(new String[]{"SE-CN"}, injected.get("sellingEntityId"));
        assertArrayEquals(new String[]{"CN-EAST"}, injected.get("region"));
        assertArrayEquals(new String[]{"WEB"}, injected.get("channel"));
    }
}
