package com.deepcommerce.adminbff.infrastructure.security;

import com.deepcommerce.adminbff.domain.work.WorkItem;
import com.deepcommerce.adminbff.infrastructure.lock.OperationLockService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 * Computes allowedActions intersection:
 * role grants ∩ domain state feasibility ∩ operation lock status.
 */
@Component
@RequiredArgsConstructor
public class AllowedActionsBuilder {

    private final OperationLockService lockService;

    private static final Set<String> WRITE_ACTIONS = Set.of(
            "confirm", "cancel", "refund", "adjust", "handle", "approve", "reject", "edit", "manage"
    );

    public List<String> build(String entityType, String entityId, List<String> domainActions) {
        UserContext ctx = UserContext.get();
        if (ctx == null || ctx.getUserId() == null) {
            return List.of();
        }

        List<String> allowed = new ArrayList<>();
        boolean locked = lockService.isLocked(entityType, entityId);
        String lockOwner = locked ? lockService.getLockOwner(entityType, entityId) : null;

        for (String action : domainActions) {
            // Permission check via role
            String permKey = inferPermissionKey(entityType, action);
            if (permKey != null && !ctx.hasPermission(permKey)) {
                continue;
            }

            // Operation lock: remove write actions if locked by another user
            if (locked && isWriteAction(action) && !ctx.getUserId().equals(lockOwner)) {
                continue;
            }

            allowed.add(action);
        }

        return allowed;
    }

    public List<String> buildReadOnly() {
        return List.of("view");
    }

    private boolean isWriteAction(String action) {
        return WRITE_ACTIONS.contains(action.toLowerCase());
    }

    public List<String> forWorkItem(WorkItem item, String userId, List<String> userRoles) {
        List<String> actions = new ArrayList<>();
        actions.add("view");

        boolean hasRole = item.getRequiredRoles() == null || item.getRequiredRoles().isEmpty()
                || (userRoles != null && userRoles.stream().anyMatch(r -> Arrays.asList(item.getRequiredRoles().split(",")).contains(r)));

        if ("pending".equals(item.getStatus()) && hasRole) {
            actions.add("claim");
        }
        if ("claimed".equals(item.getStatus()) && userId != null && userId.equals(item.getLockHolder())) {
            actions.add("release");
            actions.add("delegate");
            actions.add(item.getActionType());
        }
        return actions;
    }

    private String inferPermissionKey(String entityType, String action) {
        String prefix = switch (entityType.toUpperCase()) {
            case "ORDER" -> "oc:order:";
            case "PAYMENT" -> "oc:payment:";
            case "INVENTORY" -> "oc:inventory:";
            case "CUSTOMER" -> "oc:customer:";
            case "CARE" -> "oc:care:";
            case "ROLE" -> "sc:role:";
            case "USER" -> "sc:user:";
            default -> null;
        };
        if (prefix == null) return null;
        return prefix + action.toLowerCase();
    }
}
