package com.deepcommerce.apps.management.authorization;

import com.deepcommerce.adminbff.infrastructure.security.UserContext;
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
import java.util.Comparator;
import java.util.List;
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

    record Target(String workspaceId, String tenant, String maison, String market, String seller) {}
    record Discovery(String userId, List<Target> workspaces) {}

    private UserContext authenticate(HttpServletRequest request, HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        var credentials = Collections.list(request.getHeaders(HttpHeaders.AUTHORIZATION));
        if (credentials.size() != 1) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        var caller = identities.authenticate(credentials.get(0));
        var scope = caller.getActiveTransactionScope();
        if (scope == null || !scope.isValid()) throw denied();
        return caller;
    }

    private Set<WorkspaceGrant> grants() {
        return assignments.grants().orElseThrow(() -> new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE));
    }

    /** Bootstrap only the current verified scope. A different scope requires a new verified session. */
    @GetMapping("/admin/api/v1/auth/workspaces")
    Discovery discover(HttpServletRequest request, HttpServletResponse response) {
        var caller = authenticate(request, response);
        if (!request.getParameterMap().isEmpty() || request.getHeader("X-Workspace-Id") != null) throw denied();
        var scope = caller.getActiveTransactionScope();
        var targets = grants().stream()
                .filter(g -> g.subject().equals(caller.getUserId()) && g.tenant().equals(scope.getTenantId())
                        && g.maison().equals(scope.getMaisonId()) && g.market().equals(scope.getMarketId())
                        && g.seller().equals(scope.getSellingEntityId()))
                .map(g -> new Target(g.workspaceId(), g.tenant(), g.maison(), g.market(), g.seller()))
                .sorted(Comparator.comparing(Target::workspaceId))
                .toList();
        if (targets.isEmpty()) throw denied();
        return new Discovery(caller.getUserId(), targets);
    }

    @GetMapping("/admin/api/v1/auth/validate")
    Session validate(HttpServletRequest request, HttpServletResponse response) {
        var caller = authenticate(request, response);
        var scope = caller.getActiveTransactionScope();
        if (!TARGET.equals(request.getParameterMap().keySet())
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
        if (!grants().contains(grant)) throw denied();
        return new Session(true, grant.subject(), grant.workspaceId(), grant.tenant(), grant.maison(),
                grant.market(), grant.seller());
    }

    private static ResponseStatusException denied() {
        return new ResponseStatusException(HttpStatus.FORBIDDEN);
    }
}
