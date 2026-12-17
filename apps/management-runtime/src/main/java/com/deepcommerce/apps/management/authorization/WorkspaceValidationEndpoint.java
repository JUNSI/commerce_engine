package com.deepcommerce.apps.management.authorization;

import com.deepcommerce.adminbff.infrastructure.security.VerifiedAdminIdentityClient;
import com.deepcommerce.apps.management.authorization.ManagementOperatorAssignmentsConfiguration.WorkspaceAssignments;
import com.deepcommerce.apps.management.authorization.ManagementOperatorAssignmentsConfiguration.WorkspaceGrant;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.Collections;
import java.util.Set;

/** A positive result confirms this session and target only. Business permissions are checked per operation. */
@RestController
@Profile("management-api & !management-worker")
@ConditionalOnProperty(name = "ce.management.operator-assignments.workspaces.enabled", havingValue = "true")
@Import(VerifiedAdminIdentityClient.class)
class WorkspaceValidationEndpoint {
    private static final Set<String> TARGET = Set.of("workspaceId", "tenant", "maison", "market", "seller");
    private final VerifiedAdminIdentityClient identities;
    private final WorkspaceAssignments assignments;

    WorkspaceValidationEndpoint(VerifiedAdminIdentityClient identities, WorkspaceAssignments assignments) {
        this.identities = identities;
        this.assignments = assignments;
    }

    record Session(boolean valid, String userId, String workspaceId, String tenant, String maison,
                   String market, String seller) {}

    @GetMapping("/admin/api/v1/auth/validate")
    Session validate(HttpServletRequest request, HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        var credentials = Collections.list(request.getHeaders(HttpHeaders.AUTHORIZATION));
        if (credentials.size() != 1) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        var caller = identities.authenticate(credentials.get(0));
        var scope = caller.getActiveTransactionScope();
        if (scope == null || !scope.isValid() || !TARGET.equals(request.getParameterMap().keySet())
                || TARGET.stream().anyMatch(name -> request.getParameterValues(name).length != 1)) throw denied();
        var workspace = request.getParameter("workspaceId");
        var headers = Collections.list(request.getHeaders("X-Workspace-Id"));
        if (!headers.isEmpty() && (headers.size() != 1 || !workspace.equals(headers.get(0)))) throw denied();
        if (!scope.getTenantId().equals(request.getParameter("tenant"))
                || !scope.getMaisonId().equals(request.getParameter("maison"))
                || !scope.getMarketId().equals(request.getParameter("market"))
                || !scope.getSellingEntityId().equals(request.getParameter("seller"))) throw denied();
        var grant = new WorkspaceGrant(caller.getUserId(), workspace, scope.getTenantId(), scope.getMaisonId(),
                scope.getMarketId(), scope.getSellingEntityId());
        if (!assignments.grants().orElseThrow(() -> new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE))
                .contains(grant)) throw denied();
        return new Session(true, grant.subject(), grant.workspaceId(), grant.tenant(), grant.maison(),
                grant.market(), grant.seller());
    }

    private static ResponseStatusException denied() {
        return new ResponseStatusException(HttpStatus.FORBIDDEN);
    }
}
