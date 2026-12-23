package com.deepcommerce.apps.management.identity;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.security.role.Role;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * R2.3 MyAccess staff sync: inbound push of staff lifecycle facts into the local
 * staff/RBAC mapping tables.
 *
 * <p>Fail-closed: {@code ce.identity.myaccess.enabled=false} (default) rejects sync.
 * When enabled, the payload is validated and upserted idempotently by externalId.
 * This endpoint only persists local mapping facts; it never calls out to MyAccess
 * and never reports an external system success.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StaffSyncService {

    @Data
    public static class StaffSyncRequest {
        private String externalId;
        private String username;
        private List<String> roles;
        private Boolean active;
    }

    private final StaffIdentityRepository staffIdentityRepository;
    private final StaffRoleMappingRepository staffRoleMappingRepository;

    @Value("${ce.identity.myaccess.enabled:false}")
    private boolean enabled;

    @Transactional
    public Map<String, Object> sync(StaffSyncRequest request) {
        if (!enabled) {
            throw new DcException(DcErrorCode.FORBIDDEN, "myaccess staff sync module disabled");
        }
        if (request == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Staff sync payload is required");
        }
        String externalId = trimToNull(request.getExternalId());
        String username = trimToNull(request.getUsername());
        if (externalId == null || username == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Staff sync requires externalId and username");
        }
        if (request.getActive() == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Staff sync requires an explicit active flag");
        }
        List<String> roles = normalizeRoles(request.getRoles());

        var existing = staffIdentityRepository.findByExternalId(externalId);
        boolean created = existing.isEmpty();
        StaffIdentity staff = existing.orElseGet(StaffIdentity::new);
        staff.setExternalId(externalId);
        staff.setUsername(username);
        staff.setActive(request.getActive());
        staff.setSource("MYACCESS");
        staff.setLastSyncedAt(LocalDateTime.now());
        staffIdentityRepository.save(staff);

        staffRoleMappingRepository.deleteByExternalId(externalId);
        List<StaffRoleMapping> mappings = new ArrayList<>();
        for (String roleKey : roles) {
            StaffRoleMapping mapping = new StaffRoleMapping();
            mapping.setExternalId(externalId);
            mapping.setRoleKey(roleKey);
            mappings.add(mapping);
        }
        staffRoleMappingRepository.saveAll(mappings);

        log.info("MyAccess staff sync {} externalId={} active={} roles={}",
            created ? "created" : "updated", externalId, request.getActive(), roles);
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("externalId", externalId);
        view.put("username", username);
        view.put("active", request.getActive());
        view.put("roles", roles);
        view.put("outcome", created ? "CREATED" : "UPDATED");
        view.put("source", "MYACCESS");
        view.put("syncedAt", staff.getLastSyncedAt());
        return view;
    }

    private List<String> normalizeRoles(List<String> raw) {
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        Set<String> normalized = new LinkedHashSet<>();
        for (String role : raw) {
            String key = trimToNull(role);
            if (key == null) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Staff role keys must not be blank");
            }
            if (Role.fromKey(key) == null) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "Unknown local role key: " + key);
            }
            normalized.add(Role.fromKey(key).getKey());
        }
        return List.copyOf(normalized);
    }

    private static String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
