package com.deepcommerce.apps.management.identity;

import com.deepcommerce.apps.management.ManagementRuntimeApplication;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * R2.3 MyAccess staff sync: disabled rejection + idempotent upsert into the local
 * staff/RBAC mapping tables (real schema via idempotent migrations on H2).
 */
@SpringBootTest(classes = ManagementRuntimeApplication.class)
@ActiveProfiles("management-api")
@TestPropertySource(properties = {
    "spring.datasource.url=jdbc:h2:mem:staff_sync_module_test;DB_CLOSE_DELAY=-1;MODE=MySQL",
    "ce.identity.myaccess.enabled=true",
    "ce.outbox.relay.enabled=false"
})
class StaffSyncServiceTest {

    @Autowired StaffSyncService staffSyncService;
    @Autowired StaffIdentityRepository staffIdentityRepository;
    @Autowired StaffRoleMappingRepository staffRoleMappingRepository;

    @BeforeEach
    void clean() {
        staffRoleMappingRepository.deleteAll();
        staffIdentityRepository.deleteAll();
    }

    private StaffSyncService.StaffSyncRequest request(String externalId, String username,
                                                      List<String> roles, Boolean active) {
        StaffSyncService.StaffSyncRequest request = new StaffSyncService.StaffSyncRequest();
        request.setExternalId(externalId);
        request.setUsername(username);
        request.setRoles(roles);
        request.setActive(active);
        return request;
    }

    @Test
    void disabledModuleRejectsSyncExplicitly() {
        ReflectionTestUtils.setField(staffSyncService, "enabled", false);
        try {
            DcException error = assertThrows(DcException.class,
                () -> staffSyncService.sync(request("MA-001", "alice", List.of("ops"), true)));
            assertEquals(DcErrorCode.FORBIDDEN, error.getErrorCode());
            assertTrue(error.getMessage().contains("myaccess staff sync module disabled"));
            assertEquals(0, staffIdentityRepository.count());
            assertEquals(0, staffRoleMappingRepository.count());
        } finally {
            ReflectionTestUtils.setField(staffSyncService, "enabled", true);
        }
    }

    @Test
    void repeatedSyncUpsertsIdempotentlyAndReplacesRoles() {
        Map<String, Object> first = staffSyncService.sync(request("MA-001", "alice", List.of("ops", "cs"), true));
        assertEquals("CREATED", first.get("outcome"));
        assertEquals(List.of("ops", "cs"), first.get("roles"));

        Map<String, Object> replay = staffSyncService.sync(request("MA-001", "alice", List.of("ops", "cs"), true));
        assertEquals("UPDATED", replay.get("outcome"));
        assertEquals(1, staffIdentityRepository.count());
        assertEquals(2, staffRoleMappingRepository.count());

        Map<String, Object> offboarded = staffSyncService.sync(request("MA-001", "alice", List.of("fin"), false));
        assertEquals("UPDATED", offboarded.get("outcome"));
        assertEquals(1, staffIdentityRepository.count());
        StaffIdentity staff = staffIdentityRepository.findByExternalId("MA-001").orElseThrow();
        assertEquals(false, staff.getActive());
        assertEquals("alice", staff.getUsername());
        assertEquals(List.of("fin"),
            staffRoleMappingRepository.findByExternalId("MA-001").stream().map(StaffRoleMapping::getRoleKey).toList());
    }

    @Test
    void unknownRoleKeyIsRejectedWithoutPartialWrites() {
        DcException error = assertThrows(DcException.class,
            () -> staffSyncService.sync(request("MA-002", "bob", List.of("ops", "not_a_role"), true)));
        assertEquals(DcErrorCode.INVALID_REQUEST, error.getErrorCode());
        assertTrue(error.getMessage().contains("not_a_role"));
        assertEquals(0, staffIdentityRepository.count());
        assertEquals(0, staffRoleMappingRepository.count());
    }

    @Test
    void payloadValidationRequiresExternalIdUsernameAndActive() {
        assertEquals(DcErrorCode.INVALID_REQUEST, assertThrows(DcException.class,
            () -> staffSyncService.sync(request(" ", "bob", List.of(), true))).getErrorCode());
        assertEquals(DcErrorCode.INVALID_REQUEST, assertThrows(DcException.class,
            () -> staffSyncService.sync(request("MA-003", " ", List.of(), true))).getErrorCode());
        assertEquals(DcErrorCode.INVALID_REQUEST, assertThrows(DcException.class,
            () -> staffSyncService.sync(request("MA-003", "bob", List.of(), null))).getErrorCode());
        assertEquals(0, staffIdentityRepository.count());
    }
}
