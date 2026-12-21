package com.deepcommerce.apps.management.authorization;

import com.deepcommerce.adminbff.adapter.web.OrderTraceController;
import com.deepcommerce.adminbff.adapter.web.ReconciliationController;
import com.deepcommerce.adminbff.application.ScopedOrderTrace;
import com.deepcommerce.adminbff.application.ScopedReconciliation;
import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import com.deepcommerce.adminbff.infrastructure.security.VerifiedAdminIdentityClient;
import com.deepcommerce.apps.management.authorization.ManagementOperatorAssignmentsConfiguration.WorkspaceAssignments;
import com.deepcommerce.apps.management.authorization.ManagementOperatorAssignmentsConfiguration.WorkspaceGrant;
import com.deepcommerce.platform.ownership.ScopeIdentifier;
import com.deepcommerce.platform.security.permission.RequirePermission;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.AsyncHandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.Arrays;
import java.util.Collections;

import static org.springframework.http.HttpStatus.*;

/** Management imports only the scoped read paths. Never scan the standalone BFF or its legacy data sources. */
@Configuration(proxyBeanMethods = false)
@Profile("management-api & !management-worker")
@ConditionalOnProperty(name = {"ce.management.operator-assignments.workspaces.enabled",
        "ce.management.evidence-api.enabled"}, havingValue = "true")
@Import({VerifiedAdminIdentityClient.class, ManagementEvidenceConfiguration.Trace.class,
        ManagementEvidenceConfiguration.Reconciliation.class})
class ManagementEvidenceConfiguration implements WebMvcConfigurer {
    private final VerifiedAdminIdentityClient identities;
    private final WorkspaceAssignments assignments;

    ManagementEvidenceConfiguration(VerifiedAdminIdentityClient identities, WorkspaceAssignments assignments) {
        this.identities = identities;
        this.assignments = assignments;
    }

    @ConditionalOnProperty(name = "ce.management.order-trace.enabled", havingValue = "true")
    @Import({OrderTraceController.class, ScopedOrderTrace.class})
    static class Trace {}

    @ConditionalOnProperty(name = "ce.management.reconciliation.enabled", havingValue = "true")
    @Import({ReconciliationController.class, ScopedReconciliation.class})
    static class Reconciliation {}

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new EvidenceAccess());
    }

    private static boolean protectedHandler(Object handler) {
        return handler instanceof HandlerMethod method
                && (OrderTraceController.class.isAssignableFrom(method.getBeanType())
                || ReconciliationController.class.isAssignableFrom(method.getBeanType())
                || ManagementCallMetricsController.class.isAssignableFrom(method.getBeanType()));
    }

    private final class EvidenceAccess implements AsyncHandlerInterceptor {
        @Override
        public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
            if (!protectedHandler(handler)) return true;
            UserContext.clear();
            response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
            var credentials = Collections.list(request.getHeaders(HttpHeaders.AUTHORIZATION));
            if (credentials.size() != 1) throw new ResponseStatusException(UNAUTHORIZED);
            var caller = identities.authenticate(credentials.get(0));
            var scope = caller.getActiveTransactionScope();
            var workspaces = Collections.list(request.getHeaders("X-Workspace-Id"));
            var method = (HandlerMethod) handler;
            var permission = method.getMethodAnnotation(RequirePermission.class);
            if (scope == null || !scope.isValid() || !ScopeIdentifier.isExact(caller.getUserId())
                    || workspaces.size() != 1 || !ScopeIdentifier.isExact(workspaces.get(0))
                    || permission == null || !caller.hasPermission(permission.value())) {
                throw new ResponseStatusException(FORBIDDEN);
            }
            var grant = new WorkspaceGrant(caller.getUserId(), workspaces.get(0), scope.getTenantId(),
                    scope.getMaisonId(), scope.getMarketId(), scope.getSellingEntityId());
            if (!assignments.grants().orElseThrow(() -> new ResponseStatusException(SERVICE_UNAVAILABLE)).contains(grant))
                throw new ResponseStatusException(FORBIDDEN);
            var allowed = Arrays.stream(method.getMethod().getParameters())
                    .filter(parameter -> parameter.isAnnotationPresent(RequestParam.class))
                    .map(parameter -> parameter.getName()).toList();
            if (request.getParameterMap().entrySet().stream()
                    .anyMatch(entry -> !allowed.contains(entry.getKey()) || entry.getValue().length != 1))
                throw new ResponseStatusException(BAD_REQUEST);
            UserContext.set(caller);
            return true;
        }

        @Override
        public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
            if (protectedHandler(handler)) UserContext.clear();
        }

        @Override
        public void afterConcurrentHandlingStarted(HttpServletRequest request, HttpServletResponse response, Object handler) {
            if (protectedHandler(handler)) UserContext.clear();
        }
    }
}
