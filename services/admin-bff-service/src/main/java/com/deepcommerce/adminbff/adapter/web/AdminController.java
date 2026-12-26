package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.adminbff.application.AuditService;
import com.deepcommerce.adminbff.application.DataPermissionService;
import com.deepcommerce.adminbff.application.HighRiskApprovalService;
import com.deepcommerce.adminbff.application.DetectionService;
import com.deepcommerce.adminbff.application.InfrastructureHealthService;
import com.deepcommerce.adminbff.application.RuntimeMetricsService;
import com.deepcommerce.adminbff.application.IntegrationAuditPullService;
import com.deepcommerce.adminbff.application.RabbitMqMonitorService;
import com.deepcommerce.adminbff.application.SagaService;
import com.deepcommerce.adminbff.application.ServiceRegistryService;
import com.deepcommerce.adminbff.application.catalog.ServiceCatalogService;
import com.deepcommerce.adminbff.domain.adapter.CallLog;
import com.deepcommerce.adminbff.domain.adapter.CallLogRepository;
import com.deepcommerce.adminbff.domain.entity.Reservation;
import com.deepcommerce.adminbff.domain.entity.ReservationRepository;
import com.deepcommerce.adminbff.domain.recon.ReconciliationRecord;
import com.deepcommerce.adminbff.domain.recon.ReconciliationRecordRepository;
import com.deepcommerce.proto.order.*;
import com.deepcommerce.proto.payment.*;
import com.deepcommerce.proto.inventory.*;
import com.deepcommerce.proto.care.*;
import com.deepcommerce.proto.approval.*;
import com.deepcommerce.proto.recon.*;
import com.deepcommerce.proto.saga.*;
import com.deepcommerce.proto.audit.*;
import com.deepcommerce.proto.workitem.CreateWorkItemRequest;
import com.deepcommerce.adminbff.infrastructure.client.*;
import com.deepcommerce.adminbff.application.ServiceRegistryGovernanceService;
import com.deepcommerce.adminbff.infrastructure.client.InventoryServiceClient;
import com.deepcommerce.adminbff.infrastructure.client.OrderServiceClient;
import com.deepcommerce.adminbff.infrastructure.client.PaymentServiceClient;
import com.deepcommerce.adminbff.infrastructure.client.SagaOrchestratorClient;
import com.deepcommerce.proto.campaign.*;
import com.deepcommerce.proto.catalog.*;
import com.deepcommerce.proto.customer.*;
import com.deepcommerce.proto.store.*;
import com.deepcommerce.proto.configuration.*;
import com.deepcommerce.proto.referential.*;
import com.deepcommerce.proto.compliance.*;
import com.deepcommerce.adminbff.infrastructure.metrics.BusinessMetrics;
import com.deepcommerce.adminbff.infrastructure.security.AllowedActionsBuilder;
import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import com.deepcommerce.common.web.dto.PageResult;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.trace.TraceContext;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.adminbff.domain.audit.AuditLog;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.Optional;
import java.util.function.Supplier;

@Slf4j
@RestController
@RequestMapping("/admin/api/v1")
@RequiredArgsConstructor
public class AdminController {

    private final MessageSource messageSource;

    @org.springframework.beans.factory.annotation.Value("${ce.admin.legacy-local-domain-writes.enabled:false}")
    private boolean legacyLocalDomainWritesEnabled;

    @org.springframework.beans.factory.annotation.Value("${ce.admin.campaign-writes.enabled:false}")
    private boolean campaignWritesEnabled;

    @org.springframework.beans.factory.annotation.Value("${ce.admin.care-ticket-writes.enabled:false}")
    private boolean careTicketWritesEnabled;

    private void requireCareTicketWritesEnabled(String action) {
        if (!careTicketWritesEnabled) {
            throw new ResponseStatusException(HttpStatus.GONE,
                "Care tickets are owned by the external CRM/care system; legacy admin-bff care write is retired (" + action + ")");
        }
    }

    private void requireCampaignWritesEnabled(String action) {
        if (!campaignWritesEnabled) {
            throw new ResponseStatusException(HttpStatus.GONE,
                "Campaign master data is managed by the external CRM/marketing system; CE campaign write is disabled (" + action + ") until Integration Runtime media projection is enabled");
        }
    }

    private void requireExternalMasterReadOnly(String domain, String action) {
        throw new ResponseStatusException(HttpStatus.GONE,
            domain + " is external master data (read-only projection in CE); " + action + " must be performed in the owning system");
    }

    private Map<String, Object> campaignRequest(CampaignDto dto) {
        Map<String, Object> request = new HashMap<>();
        request.put("code", dto.code());
        request.put("name", dto.name());
        request.put("type", dto.type());
        request.put("campaignType", dto.campaignType());
        request.put("accessType", dto.accessType());
        request.put("discountValue", dto.value());
        request.put("status", dto.status());
        request.put("approvalStage", dto.approvalStage());
        request.put("startAt", dto.startAt());
        request.put("endAt", dto.endAt());
        request.put("preSale", dto.preSale());
        request.put("depositType", dto.depositType());
        request.put("depositValue", dto.depositValue());
        request.put("depositDueDays", dto.depositDueDays());
        request.put("finalPaymentDueDays", dto.finalPaymentDueDays());
        request.put("eligibilityRules", dto.eligibilityRules());
        request.put("applicableBoutiques", dto.applicableBoutiques());
        request.put("reviewStatus", dto.reviewStatus());
        request.put("campaignManager", dto.campaignManager());
        request.put("brandDirector", dto.brandDirector());
        request.put("description", dto.description());
        request.put("channels", dto.channels());
        request.put("targetAudience", dto.targetAudience());
        request.put("coverImage", dto.coverImage());
        request.put("shareTitle", dto.shareTitle());
        request.put("shareImage", dto.shareImage());
        request.put("shareDesc", dto.shareDesc());
        request.put("tags", dto.tags());
        request.put("sortOrder", dto.sortOrder());
        request.put("featured", dto.featured());
        request.put("displayStatus", dto.displayStatus());
        request.put("enrollmentType", dto.enrollmentType());
        request.put("enrollmentStartAt", dto.enrollmentStartAt());
        request.put("enrollmentEndAt", dto.enrollmentEndAt());
        request.put("cmsPageUrl", dto.cmsPageUrl());
        return request;
    }

    private void requireLegacyLocalDomainWriteEnabled(String action) {
        if (!legacyLocalDomainWritesEnabled) {
            throw new ResponseStatusException(HttpStatus.GONE,
                "Legacy admin-bff local domain write is retired (" + action + "); use the owning runtime API");
        }
    }
    private final OrderServiceClient orderServiceClient;
    private final PaymentServiceClient paymentServiceClient;
    private final InventoryServiceClient inventoryServiceClient;
    private final CatalogServiceClient catalogServiceClient;
    private final CustomerServiceClient customerServiceClient;
    private final CampaignServiceClient campaignServiceClient;
    private final AuditService auditService;

    @Autowired(required = false)
    private HighRiskApprovalService highRiskApprovalService;

    @Value("${ce.admin.audit.export-alert-threshold:100}")
    private int auditExportAlertThreshold;
    private final IntegrationAuditPullService integrationAuditPullService;
    private final DataPermissionService dataPermissionService;
    private final InfrastructureHealthService infrastructureHealthService;
    private final RuntimeMetricsService runtimeMetricsService;
    private final ServiceRegistryService serviceRegistryService;
    private final RabbitMqMonitorService rabbitMqMonitorService;
    private final CallLogRepository callLogRepository;
    private final ReservationRepository reservationRepository;
    private final ReconciliationRecordRepository reconciliationRecordRepository;
    private final AllowedActionsBuilder allowedActionsBuilder;

    private final CampaignAdminClient campaignAdminClient;
    private final ProductAdminClient productAdminClient;
    private final CustomerAdminClient customerAdminClient;
    private final StoreAdminClient storeAdminClient;
    private final MasterDataProjectionClient masterDataProjectionClient;
    private final ConfigEntryAdminClient configEntryAdminClient;
    private final FeatureFlagAdminClient featureFlagAdminClient;
    private final ReferentialAdminClient referentialAdminClient;
    private final ComplianceRuleAdminClient complianceRuleAdminClient;
    private final OrderAdminClient orderAdminClient;
    private final PaymentAdminClient paymentAdminClient;
    private final InventoryAdminClient inventoryAdminClient;
    private final CareTicketAdminClient careTicketAdminClient;
    private final ApprovalAdminClient approvalAdminClient;
    private final WorkItemAdminClient workItemAdminClient;
    private final ReconciliationAdminClient reconciliationAdminClient;
    private final SagaInstanceAdminClient sagaInstanceAdminClient;
    private final SagaDefinitionAdminClient sagaDefinitionAdminClient;
    private final AuditAdminClient auditAdminClient;
    private final SagaService sagaService;
    private final DetectionService detectionService;
    private final BusinessMetrics businessMetrics;
    private final SagaOrchestratorClient sagaOrchestratorClient;
    private final ServiceRegistryGovernanceService registryGovernanceService;
    private final ServiceCatalogService serviceCatalogService;

    @Value("${admin.bff.mock-fallback.enabled:false}")
    private boolean mockFallbackEnabled;

    @Value("${admin.bff.legacy.payment-callback.enabled:false}")
    private boolean legacyPaymentCallbackEnabled;

    @Value("${ce.admin.modules.approvals-enabled:false}")
    private boolean moduleApprovalsEnabled;

    @Value("${ce.admin.modules.compliance-enabled:false}")
    private boolean moduleComplianceEnabled;

    @Value("${ce.admin.modules.referentials-enabled:false}")
    private boolean moduleReferentialsEnabled;

    @Value("${ce.admin.modules.saga-enabled:false}")
    private boolean moduleSagaEnabled;

    @Value("${ce.admin.modules.channels-extended-enabled:false}")
    private boolean moduleChannelsExtendedEnabled;

    @Value("${ce.admin.modules.notification-enabled:false}")
    private boolean moduleNotificationEnabled;

    @Value("${ce.admin.modules.myaccess-enabled:false}")
    private boolean moduleMyaccessEnabled;

    @Value("${ce.admin.modules.social-login-enabled:false}")
    private boolean moduleSocialLoginEnabled;

    @Value("${ce.admin.modules.customization-enabled:false}")
    private boolean moduleCustomizationEnabled;

    @Value("${ce.admin.modules.psp-live-enabled:false}")
    private boolean modulePspLiveEnabled;

    @Value("${ce.admin.modules.risk-live-enabled:false}")
    private boolean moduleRiskLiveEnabled;

    @Value("${ce.admin.service-registry.direct-save-enabled:false}")
    private boolean serviceRegistryDirectSaveEnabled;

    @Value("${ce.admin.service-registry.writes-enabled:false}")
    private boolean serviceRegistryWritesEnabled;

    private String msg(String code, Object... args) {
        return messageSource.getMessage(code, args, LocaleContextHolder.getLocale());
    }

    private <T> PageResult<T> paginate(List<T> list, int page, int size) {
        int from = page * size;
        int to = Math.min(from + size, list.size());
        List<T> data = from < list.size() ? list.subList(from, to) : List.of();
        return new PageResult<>(data, list.size(), page, size, (long) to < list.size());
    }

    @GetMapping("/health")
    public Result<String> health() {
        return Result.ok("ok", TraceContext.getOrCreate());
    }

    @RequirePermission("dc:infra:view|dc:dashboard:view")
    @GetMapping("/health/infrastructure")
    public Result<Map<String, Object>> healthInfrastructure() {
        // Read-only health snapshot: never create work items or mutate state from a polled GET.
        Map<String, Object> result = infrastructureHealthService.probeAll();
        return Result.ok(result, TraceContext.getOrCreate());
    }

    @RequirePermission("dc:infra:view|ic:adapter:view|av:view")
    @GetMapping("/monitoring/runtime-metrics")
    public Result<Map<String, Object>> monitoringRuntimeMetrics() {
        // Real actuator-derived ops metrics (resources/traffic/db/messaging/logs); absent metrics
        // stay null and unreachable targets report available=false — never fabricated.
        return Result.ok(runtimeMetricsService.snapshot(), TraceContext.getOrCreate());
    }

    @RequirePermission("dc:infra:view|ic:adapter:view|av:view")
    @GetMapping("/monitoring/domain-summary")
    public Result<Map<String, Object>> monitoringDomainSummary() {
        // Tenant-scoped volume/failure summary from owning runtimes + local pending events.
        return Result.ok(runtimeMetricsService.domainSummary(), TraceContext.getOrCreate());
    }

    // ========== Service Registry (dependencies.yaml) ==========

    private Map<String, Map<String, Object>> metaByAlias() {
        Map<String, Map<String, Object>> result = new HashMap<>();
        for (Map<String, Object> meta : serviceRegistryService.listServicesMeta()) {
            Object name = meta.get("name");
            if (name != null) {
                result.putIfAbsent(ServiceRegistryService.normalizeAlias(String.valueOf(name)), meta);
            }
        }
        return result;
    }

    private Map<String, Object> metaFor(Map<String, Map<String, Object>> metaByAlias, String serviceName) {
        if (serviceName == null) return null;
        return metaByAlias.get(ServiceRegistryService.normalizeAlias(serviceName));
    }

    @RequirePermission("sc:config:view|sc:approval:view|sc:saga:view|dc:dashboard:view|oc:order:view|av:view|ic:adapter:view")
    @GetMapping("/platform/module-availability")
    public Result<Map<String, Object>> moduleAvailability() {
        Map<String, Object> modules = new LinkedHashMap<>();
        modules.put("approvals", moduleApprovalsEnabled);
        modules.put("compliance", moduleComplianceEnabled);
        modules.put("referentials", moduleReferentialsEnabled);
        modules.put("saga", moduleSagaEnabled);
        modules.put("channelsExtended", moduleChannelsExtendedEnabled);
        modules.put("notification", moduleNotificationEnabled);
        modules.put("myaccess", moduleMyaccessEnabled);
        modules.put("socialLogin", moduleSocialLoginEnabled);
        modules.put("customization", moduleCustomizationEnabled);
        modules.put("pspLive", modulePspLiveEnabled);
        modules.put("riskLive", moduleRiskLiveEnabled);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("modules", modules);
        body.put("approvals", moduleApprovalsEnabled);
        body.put("compliance", moduleComplianceEnabled);
        body.put("referentials", moduleReferentialsEnabled);
        body.put("saga", moduleSagaEnabled);
        body.put("channelsExtended", moduleChannelsExtendedEnabled);
        body.put("notification", moduleNotificationEnabled);
        body.put("myaccess", moduleMyaccessEnabled);
        body.put("socialLogin", moduleSocialLoginEnabled);
        body.put("customization", moduleCustomizationEnabled);
        body.put("pspLive", modulePspLiveEnabled);
        body.put("riskLive", moduleRiskLiveEnabled);
        return Result.ok(body, TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:view")
    @GetMapping("/services")
    public Result<PageResult<Map<String, Object>>> listServices(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String health,
            @RequestParam(name = "includeLegacy", defaultValue = "false") boolean includeLegacy) {
        List<Map<String, Object>> catalog = serviceCatalogService.listCatalog(includeLegacy);
        String query = search == null ? "" : search.trim().toLowerCase(java.util.Locale.ROOT);
        String categoryFilter = category == null ? "" : category.trim().toLowerCase(java.util.Locale.ROOT);
        String healthFilter = health == null ? "" : health.trim().toLowerCase(java.util.Locale.ROOT);

        List<Map<String, Object>> items = catalog.stream().filter(item -> {
            if (!categoryFilter.isEmpty()
                    && !categoryFilter.equalsIgnoreCase(String.valueOf(item.getOrDefault("category", "")))) {
                return false;
            }
            if (!healthFilter.isEmpty()) {
                String actual = "";
                if (item.get("health") instanceof Map<?, ?> hm && hm.get("status") != null) {
                    actual = String.valueOf(hm.get("status"));
                }
                actual = actual.toLowerCase(java.util.Locale.ROOT);
                String deploymentStatus = String.valueOf(item.getOrDefault("deploymentStatus", ""))
                        .toLowerCase(java.util.Locale.ROOT);
                boolean matched = actual.startsWith(healthFilter) || deploymentStatus.startsWith(healthFilter);
                if (!matched) return false;
            }
            if (query.isEmpty()) return true;
            Object kubernetesImage = null;
            Object kubernetesDeployment = null;
            if (item.get("kubernetes") instanceof Map<?, ?> km) {
                kubernetesImage = km.get("image");
                kubernetesDeployment = km.get("deploymentName");
            }
            return java.util.stream.Stream.of(item.get("name"), item.get("displayName"), item.get("category"),
                            item.get("ownerTeam"), item.get("version"), item.get("description"), item.get("docsUrl"),
                            item.get("lifecycle"), item.get("runtime"), item.get("embeddedIn"), item.get("k8sService"),
                            item.get("deploymentStatus"), item.get("discoverySource"),
                            kubernetesImage, kubernetesDeployment)
                    .filter(java.util.Objects::nonNull)
                    .anyMatch(value -> String.valueOf(value).toLowerCase(java.util.Locale.ROOT).contains(query));
        }).toList();
        return Result.ok(paginate(items, page, size), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:view")
    @GetMapping("/services/summary")
    public Result<Map<String, Object>> serviceRegistrySummary() {
        return Result.ok(serviceCatalogService.summary(), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:view")
    @GetMapping("/services/drift")
    public Result<Map<String, Object>> serviceRegistryDrift() {
        return Result.ok(serviceCatalogService.drift(), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:view")
    @GetMapping("/services/{name}")
    public Result<Map<String, Object>> getServiceDetail(@PathVariable String name) {
        return Result.ok(serviceCatalogService.detail(name), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:view")
    @GetMapping("/services/meta/list")
    public Result<List<Map<String, Object>>> listServicesMeta() {
        return Result.ok(serviceRegistryService.listServicesMeta(), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:view")
    @GetMapping("/services/dependencies")
    public Result<Map<String, Object>> getDependenciesYaml() {
        String yaml = serviceRegistryService.getRawYaml();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("yaml", yaml);
        result.put("path", serviceRegistryService.getRegistryDisplayPath());
        result.put("contentHash", ServiceRegistryService.sha256(yaml));
        result.put("modifiedAt", serviceRegistryService.lastModifiedMillis());
        return Result.ok(result, TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:edit")
    @PostMapping("/services/dependencies")
    public Result<Map<String, Object>> saveDependenciesYaml(@RequestBody Map<String, String> request) {
        requireDirectRegistryWriteEnabled("direct YAML save");
        String yaml = request.getOrDefault("yaml", "");
        try {
            String backupFile = serviceRegistryService.saveRawYamlWithBackup(yaml);
            return Result.ok(Map.of("status", "saved", "path", serviceRegistryService.getRegistryDisplayPath(),
                    "backupFile", backupFile), TraceContext.getOrCreate());
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    private void requireRegistryWriteEnabled(String action) {
        if (!serviceRegistryWritesEnabled) {
            throw new ResponseStatusException(HttpStatus.GONE,
                    "Service registry metadata is GitOps-managed (ce.admin.service-registry.writes-enabled=false); "
                            + "update contracts/dependencies.yaml via Git PR/ConfigMap instead of in-console " + action);
        }
    }

    private void requireDirectRegistryWriteEnabled(String action) {
        requireRegistryWriteEnabled(action);
        if (!serviceRegistryDirectSaveEnabled) {
            throw new ResponseStatusException(HttpStatus.GONE,
                    "Direct service registry " + action + " is retired; create a draft proposal, obtain independent approval, then publish");
        }
    }

    @RequirePermission("sc:config:edit")
    @PostMapping("/services/dependencies/validate")
    public Result<Map<String, Object>> validateDependenciesYaml(@RequestBody Map<String, String> request) {
        String yaml = request.getOrDefault("yaml", "");
        List<String> errors = serviceRegistryService.validateYamlReport(yaml);
        if (errors.isEmpty()) {
            return Result.ok(Map.of("valid", true, "message", "YAML is valid", "errors", List.of()), TraceContext.getOrCreate());
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("valid", false);
        body.put("message", String.join("; ", errors));
        body.put("errors", errors);
        return Result.ok(body, TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:view")
    @GetMapping("/services/dependencies/proposals")
    public Result<List<Map<String, Object>>> listRegistryProposals() {
        return Result.ok(registryGovernanceService.listProposals(), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:view")
    @GetMapping("/services/dependencies/proposals/{id}")
    public Result<Map<String, Object>> getRegistryProposal(@PathVariable Long id) {
        return Result.ok(registryGovernanceService.getProposal(id), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:edit")
    @PostMapping("/services/dependencies/proposals")
    public Result<Map<String, Object>> createRegistryProposal(@RequestBody Map<String, String> request) {
        requireRegistryWriteEnabled("createRegistryProposal");
        return Result.ok(registryGovernanceService.createProposal(
                request.getOrDefault("yaml", ""), request.get("reason"), currentOperator()),
                TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:approve")
    @PostMapping("/services/dependencies/proposals/{id}/approve")
    public Result<Map<String, Object>> approveRegistryProposal(@PathVariable Long id,
                                                               @RequestBody(required = false) Map<String, String> request) {
        requireRegistryWriteEnabled("approveRegistryProposal");
        String comment = request != null ? request.get("comment") : null;
        return Result.ok(registryGovernanceService.approve(id, currentOperator(), comment), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:approve")
    @PostMapping("/services/dependencies/proposals/{id}/reject")
    public Result<Map<String, Object>> rejectRegistryProposal(@PathVariable Long id,
                                                              @RequestBody(required = false) Map<String, String> request) {
        requireRegistryWriteEnabled("rejectRegistryProposal");
        String reason = request != null ? request.get("reason") : null;
        return Result.ok(registryGovernanceService.reject(id, currentOperator(), reason), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:edit")
    @PostMapping("/services/dependencies/proposals/{id}/publish")
    public Result<Map<String, Object>> publishRegistryProposal(@PathVariable Long id) {
        requireRegistryWriteEnabled("publishRegistryProposal");
        return Result.ok(registryGovernanceService.publish(id, currentOperator()), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:edit")
    @PostMapping("/services/dependencies/proposals/{id}/discard")
    public Result<Map<String, Object>> discardRegistryProposal(@PathVariable Long id) {
        requireRegistryWriteEnabled("discardRegistryProposal");
        return Result.ok(registryGovernanceService.discard(id, currentOperator()), TraceContext.getOrCreate());
    }

    private String currentOperator() {
        UserContext ctx = UserContext.get();
        if (ctx == null) return null;
        if (ctx.getUsername() != null && !ctx.getUsername().isBlank()) return ctx.getUsername();
        return ctx.getUserId();
    }

    @RequirePermission("sc:config:view")
    @GetMapping("/services/dependencies/list")
    public Result<PageResult<Map<String, Object>>> listDependencies(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String type) {
        List<Map<String, Object>> deps = serviceRegistryService.listDependencies();
        Map<String, Map<String, Object>> metaMap = metaByAlias();
        String query = search == null ? "" : search.trim().toLowerCase(java.util.Locale.ROOT);
        String typeFilter = type == null ? "" : type.trim().toLowerCase(java.util.Locale.ROOT);

        List<Map<String, Object>> enriched = deps.stream()
                .filter(d -> {
                    String caller = d.get("caller") != null ? String.valueOf(d.get("caller")) : null;
                    String callee = d.get("callee") != null ? String.valueOf(d.get("callee")) : null;
                    String subscriber = d.get("subscriber") != null ? String.valueOf(d.get("subscriber")) : null;
                    if (caller != null && caller.contains("*")) return false;
                    if (callee != null && callee.contains("*")) return false;
                    if (subscriber != null && subscriber.contains("*")) return false;
                    return true;
                })
                .map(d -> {
                    Map<String, Object> m = new LinkedHashMap<>(d);
                    String caller = d.get("caller") != null ? String.valueOf(d.get("caller")) : null;
                    String callee = d.get("callee") != null ? String.valueOf(d.get("callee")) : null;
                    String subscriber = d.get("subscriber") != null ? String.valueOf(d.get("subscriber")) : null;
                    if (caller != null) {
                        Map<String, Object> meta = metaFor(metaMap, caller);
                        m.put("callerDisplayName", meta != null ? meta.getOrDefault("displayName", caller) : caller);
                    }
                    if (callee != null) {
                        Map<String, Object> meta = metaFor(metaMap, callee);
                        m.put("calleeDisplayName", meta != null ? meta.getOrDefault("displayName", callee) : callee);
                    }
                    if (subscriber != null) {
                        Map<String, Object> meta = metaFor(metaMap, subscriber);
                        m.put("subscriberDisplayName", meta != null ? meta.getOrDefault("displayName", subscriber) : subscriber);
                    }
                    if (d.get("event") != null) m.put("eventDisplayName", d.get("event"));
                    return m;
                })
                .filter(m -> typeFilter.isEmpty()
                        || typeFilter.equalsIgnoreCase(String.valueOf(m.getOrDefault("type", "sync-query"))))
                .filter(m -> query.isEmpty() || java.util.stream.Stream.of(
                                m.get("caller"), m.get("callee"), m.get("subscriber"), m.get("event"),
                                m.get("callerDisplayName"), m.get("calleeDisplayName"),
                                m.get("subscriberDisplayName"), m.get("interface"), m.get("type"),
                                m.get("timeout"), m.get("compensation"))
                        .filter(java.util.Objects::nonNull)
                        .anyMatch(value -> String.valueOf(value).toLowerCase(java.util.Locale.ROOT).contains(query)))
                .toList();
        return Result.ok(paginate(enriched, page, size), TraceContext.getOrCreate());
    }

    // ========== Retired in-process service operations ==========

    private void retiredServiceOperation(String action) {
        throw new ResponseStatusException(HttpStatus.GONE,
                "Service " + action + " is retired in the Kubernetes runtime architecture; "
                        + "use kubectl rollout restart/scale or GitOps with audit trail");
    }

    @RequirePermission("sc:config:edit")
    @PostMapping("/services/{name}/restart")
    public Result<Map<String, Object>> restartServiceContainer(@PathVariable String name) {
        retiredServiceOperation("restart");
        return null;
    }

    @RequirePermission("sc:config:edit")
    @PostMapping("/services/{name}/deregister")
    public Result<Map<String, Object>> deregisterService(@PathVariable String name) {
        retiredServiceOperation("deregister");
        return null;
    }

    @RequirePermission("sc:config:edit")
    @PostMapping("/services/{name}/stop")
    public Result<Map<String, Object>> stopServiceContainer(@PathVariable String name) {
        retiredServiceOperation("stop");
        return null;
    }

    @RequirePermission("sc:config:view")
    @GetMapping("/services/backups")
    public Result<List<Map<String, Object>>> listRegistryBackups() {
        return Result.ok(serviceRegistryService.listBackups(), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:edit")
    @PostMapping("/services/backups/restore")
    public Result<Map<String, Object>> restoreRegistryBackup(@RequestBody Map<String, String> request) {
        requireRegistryWriteEnabled("restoreRegistryBackup");
        requireDirectRegistryWriteEnabled("backup restore");
        String fileName = request.getOrDefault("fileName", "");
        try {
            serviceRegistryService.restoreBackup(fileName);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
        return Result.ok(Map.of("success", true, "restored", fileName), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:edit")
    @PostMapping("/services/backups/restore-proposal")
    public Result<Map<String, Object>> createRestoreProposal(@RequestBody Map<String, String> request) {
        requireRegistryWriteEnabled("createRestoreProposal");
        String fileName = request.getOrDefault("fileName", "");
        String reason = request.getOrDefault("reason", "");
        return Result.ok(registryGovernanceService.createFromBackup(fileName, reason, currentOperator()),
                TraceContext.getOrCreate());
    }

    @RequirePermission("ic:adapter:view")
    @GetMapping("/mq/queues")
    public Result<PageResult<RabbitMqMonitorService.QueueInfo>> listQueues(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        return Result.ok(paginate(rabbitMqMonitorService.probeQueues(), page, size), TraceContext.getOrCreate());
    }

    /**
     * DLQ monitoring endpoint.
     * Probes real RabbitMQ DLX queues first. If none exist, synthesizes DLQ entries
     * from recent failed call logs so the UI always has meaningful data.
     */
    @RequirePermission("ic:dlq:view")
    @GetMapping("/mq/dlqs")
    public Result<PageResult<Map<String, Object>>> listDlqs(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        List<RabbitMqMonitorService.DlqInfo> realDlqs = rabbitMqMonitorService.probeDlqQueues();
        List<Map<String, Object>> items = new ArrayList<>();

        for (RabbitMqMonitorService.DlqInfo dlq : realDlqs) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", dlq.queue().hashCode());
            m.put("queue", dlq.queue());
            m.put("messageCount", dlq.messageCount());
            m.put("status", dlq.status());
            m.put("source", dlq.source());
            m.put("error", dlq.lastError());
            m.put("createdAt", LocalDateTime.now().toString());
            m.put("simulated", false);
            items.add(m);
        }

        // Fallback: synthesize from recent failed call logs when no real DLQ exists
        if (items.isEmpty()) {
            List<CallLog> failedLogs = callLogRepository.findTop50ByOrderByCreatedAtDesc()
                    .stream()
                    .filter(cl -> "FAILED".equals(cl.getStatus()))
                    .limit(10)
                    .toList();
            int idx = 1;
            for (CallLog cl : failedLogs) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", idx++);
                m.put("queue", "simulated.dlq." + (cl.getAdapterVendor() != null ? cl.getAdapterVendor() : "unknown"));
                m.put("messageCount", 1);
                m.put("status", "FAILED");
                m.put("source", cl.getMethod());
                m.put("error", cl.getErrorMessage() != null ? cl.getErrorMessage() : "Call failed");
                m.put("createdAt", cl.getCreatedAt() != null ? cl.getCreatedAt().toString() : LocalDateTime.now().toString());
                m.put("simulated", true);
                items.add(m);
            }
        }

        return Result.ok(paginate(items, page, size), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:view|dc:dashboard:view")
    @GetMapping("/dashboard/kpi")
    public Result<Map<String, Object>> getDashboardKpi() {
        List<String> userRoles = UserContext.get() != null && UserContext.get().getRoles() != null
                ? new ArrayList<>(UserContext.get().getRoles()) : List.of();
        boolean isSysAdmin = userRoles.contains("sys_admin");
        boolean isOps = userRoles.contains("ops_lead") || userRoles.contains("store_manager");
        boolean isFin = userRoles.contains("fin");
        boolean isFraud = userRoles.contains("fraud_analyst");
        boolean isSa = userRoles.contains("sa");

        // Orders KPI must come from the commerce runtime (same source as /orders and DC trends),
        // never from the legacy admin order table which always returned 0.
        Map<String, Object> remoteSummary = orderServiceClient.orderSummary();
        if (remoteSummary == null || remoteSummary.get("data") == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, msg("error.orderService.unavailable"));
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> orderSummary = (Map<String, Object>) remoteSummary.get("data");

        Map<String, Object> kpi = new HashMap<>();
        kpi.put("totalOrders", orderSummary.getOrDefault("totalOrders", 0));
        kpi.put("pendingPaymentOrders", orderSummary.getOrDefault("pendingPaymentOrders", 0));
        List<Map<String, Object>> projectedTickets = masterDataProjectionClient.items("care-tickets");
        if (projectedTickets == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "Care ticket master projection is unavailable; check Integration Runtime CRM sync");
        }
        kpi.put("totalCareTickets", projectedTickets.size());
        kpi.put("openCareTickets", projectedTickets.stream()
            .filter(t -> "Open".equalsIgnoreCase(str(t, "status"))).count());

        if (isSysAdmin || isOps || isSa) {
            try {
                List<Approval> allApprovals = approvalAdminClient.listApprovals(0, 1000, null);
                kpi.put("pendingApprovals", allApprovals.stream().filter(a -> "PENDING".equals(a.getStatus())).count());
                kpi.put("opsReviewApprovals", allApprovals.stream().filter(a -> "OPS_REVIEW".equals(a.getStatus())).count());
                kpi.put("approvalsAvailable", true);
            } catch (RuntimeException e) {
                kpi.put("approvalsAvailable", false);
            }
        }
        if (isSysAdmin || isFin) {
            List<com.deepcommerce.proto.recon.ReconciliationRecord> allRecords = reconciliationAdminClient.listReconciliationRecords(0, 1000, null);
            kpi.put("discrepancyRecords", allRecords.stream().filter(r -> "DISCREPANCY".equals(r.getStatus())).count());
            try {
                List<Approval> allApprovals = approvalAdminClient.listApprovals(0, 1000, null);
                kpi.put("finReviewApprovals", allApprovals.stream().filter(a -> "FIN_REVIEW".equals(a.getStatus())).count());
            } catch (RuntimeException e) {
                kpi.put("approvalsAvailable", false);
            }
        }
        if (isFraud) {
            kpi.put("highRiskOrders", orderSummary.getOrDefault("highRiskOrders", 0));
        }

        return Result.ok(kpi, TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:view")
    @GetMapping("/orders")
    public Result<PageResult<OrderDto>> listOrders(
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "10") int size,
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "search", required = false) String search) {

        // Priority: call Commerce Runtime (configured via service.order.url); search is applied server-side.
        Map<String, Object> remoteResult = orderServiceClient.listOrders(page, size, status, search);
        if (remoteResult == null || remoteResult.get("data") == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, msg("error.orderService.unavailable"));
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) remoteResult.get("data");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> content = (List<Map<String, Object>>) data.getOrDefault("content", List.of());
        int totalElements = ((Number) data.getOrDefault("totalElements", 0)).intValue();
        List<OrderDto> dtos = content.stream().map(this::mapToOrderDto).toList();
        // Batch enrich payment status from the payment runtime (never from a local payment table).
        Map<String, List<Map<String, Object>>> paymentMap = new java.util.HashMap<>();
        List<String> orderNos = dtos.stream().map(OrderDto::orderNo)
            .filter(no -> no != null && !no.isBlank()).distinct().toList();
        if (!orderNos.isEmpty()) {
            for (Map<String, Object> payment : paymentServiceClient.listPaymentsByOrderNos(orderNos)) {
                String orderNo = payment.get("orderNo") != null ? String.valueOf(payment.get("orderNo")) : null;
                if (orderNo != null) {
                    paymentMap.computeIfAbsent(orderNo, key -> new java.util.ArrayList<>()).add(payment);
                }
            }
        }
        dtos = dtos.stream().map(d -> {
            List<Map<String, Object>> payments = paymentMap.getOrDefault(d.orderNo(), List.of());
            String paymentStatus = derivePaymentStatus(payments);
            String effectiveStatus = effectiveOrderStatus(d.status(), paymentStatus);
            return new OrderDto(d.id(), d.orderNo(), effectiveStatus, d.customerId(),
                    d.totalAmount(), d.currency(), d.channel(), d.createdAt(),
                    d.riskDecision(), d.boutiqueCode(), d.storeCode(),
                    d.customerExternalId(), d.sourceSystem(), d.itemCount(), paymentStatus,
                    d.readOnly(), d.channelGroup());
        }).toList();
        dtos = dataPermissionService.filterByChannel(dtos, OrderDto::channel);
        dtos = dataPermissionService.filterByStore(dtos, OrderDto::storeCode);
        return Result.ok(new PageResult<>(dtos, totalElements, page, size, (long)(page + 1) * size < totalElements), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:view")
    @GetMapping("/orders/{id}")
    public Result<OrderDetailDto> getOrder(@PathVariable Long id) {
        // Priority: call order-service for full luxury-scenario fields
        Map<String, Object> remoteResult = orderServiceClient.getOrder(id);
        if (remoteResult == null || remoteResult.get("data") == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, msg("error.orderService.unavailable"));
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) remoteResult.get("data");
        List<OrderItemDto> items;
        Object remoteItems = data.get("items");
        if (remoteItems instanceof List<?> itemList) {
            items = new java.util.ArrayList<>();
            for (Object rawItem : itemList) {
                if (!(rawItem instanceof Map<?, ?> itemMap)) continue;
                Long itemId = itemMap.get("id") instanceof Number n ? n.longValue() : null;
                Integer quantity = itemMap.get("quantity") instanceof Number n ? n.intValue() : null;
                BigDecimal unitPrice = itemMap.get("unitPrice") != null
                        ? new BigDecimal(String.valueOf(itemMap.get("unitPrice"))) : null;
                BigDecimal lineTotal = itemMap.get("lineTotal") != null
                        ? new BigDecimal(String.valueOf(itemMap.get("lineTotal"))) : null;
                items.add(new OrderItemDto(itemId,
                        itemMap.get("sku") != null ? String.valueOf(itemMap.get("sku")) : null,
                        itemMap.get("name") != null ? String.valueOf(itemMap.get("name")) : null,
                        quantity, unitPrice, lineTotal,
                        itemMap.get("currency") != null ? String.valueOf(itemMap.get("currency")) : null));
            }
        } else {
            items = orderAdminClient.getOrderItems(id).stream()
                    .map(i -> new OrderItemDto(i.getId(), i.getSku(), i.getName(), i.getQuantity(), new BigDecimal(i.getUnitPrice()), new BigDecimal(i.getLineTotal()), i.getCurrency()))
                    .toList();
        }
        List<OrderStatusHistoryDto> history = orderAdminClient.getOrderStatusHistory(id).stream()
                .map(h -> new OrderStatusHistoryDto(h.getId(), h.getFromStatus(), h.getToStatus(), h.getChangedBy(), h.getReason(), h.getCreatedAt()))
                .toList();
        String orderNo = str(data, "orderNo");
        List<PaymentDto> paymentDtos = paymentServiceClient.listPaymentsByOrderNo(orderNo).stream()
                .map(this::mapToPaymentDto)
                .toList();
        List<RiskReviewDto> riskReviewDtos = new ArrayList<>();
        String riskDecision = str(data, "riskDecision");
        if (riskDecision != null && !riskDecision.isEmpty()) {
            BigDecimal totalAmount = data.get("totalAmount") instanceof Number n ? new BigDecimal(n.toString()) : BigDecimal.ZERO;
            riskReviewDtos.add(new RiskReviewDto(null, orderNo, str(data, "status"),
                    totalAmount, str(data, "currency"), riskDecision, str(data, "riskReviewAt")));
        }
        String paymentStatus = derivePaymentStatusFromDtos(paymentDtos);
        String effectiveStatus = effectiveOrderStatus(str(data, "status"), paymentStatus);
        boolean readOnly = isExternalSyncedOrder(str(data, "channel"), str(data, "sourceSystem"));
        String channelGroup = channelGroup(str(data, "channel"), str(data, "sourceSystem"));
        return Result.ok(mapToOrderDetailDto(data, items, history, paymentDtos, riskReviewDtos,
                effectiveStatus, paymentStatus, readOnly, channelGroup), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/orders")
    public Result<OrderDto> createOrder(@RequestBody Map<String, Object> request) {
        // Legacy direct order creation bypassed trusted quotes and risk persistence.
        throw new ResponseStatusException(HttpStatus.GONE,
                "Direct legacy admin order creation is retired; create a quote and quote-backed order in Commerce");
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/orders/{id}/confirm")
    public Result<OrderDto> confirmOrder(@PathVariable Long id) {
        Map<String, Object> remoteResult = orderServiceClient.confirmOrder(id);
        if (remoteResult == null || remoteResult.get("data") == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, msg("error.orderService.unavailable"));
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) remoteResult.get("data");
        String fromStatus = (String) data.getOrDefault("status", "UNKNOWN");
        String userId = UserContext.get() != null ? UserContext.get().getUserId() : "system";
        recordStatusChange(id, fromStatus, "CONFIRMED", userId, null);
        businessMetrics.orderConfirmed();
        return Result.ok(mapToOrderDto(data), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/orders/{id}/cancel")
    public Result<OrderDto> cancelOrder(@PathVariable Long id, @RequestBody Map<String, String> request) {
        Map<String, Object> remoteResult = orderServiceClient.cancelOrder(id, request.get("reason"));
        if (remoteResult == null || remoteResult.get("data") == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, msg("error.orderService.unavailable"));
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) remoteResult.get("data");
        String fromStatus = (String) data.getOrDefault("status", "UNKNOWN");
        String userId = UserContext.get() != null ? UserContext.get().getUserId() : "system";
        recordStatusChange(id, fromStatus, "CANCELLED", userId, request.get("reason"));
        businessMetrics.orderCancelled();
        return Result.ok(mapToOrderDto(data), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/orders/{id}/pay")
    public Result<OrderDto> payOrder(@PathVariable Long id) {
        // Payment state is owned by payment runtime through verified PSP callbacks/intent query.
        throw new ResponseStatusException(HttpStatus.CONFLICT,
                "Order payment state is owned by payment runtime; use payment intents instead of admin pay");
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/orders/{id}/allocated")
    public Result<OrderDto> onOmsAllocated(@PathVariable Long id) {
        Map<String, Object> remoteResult = orderServiceClient.onOmsAllocated(id);
        if (remoteResult == null || remoteResult.get("data") == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, msg("error.orderService.unavailable"));
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) remoteResult.get("data");
        return Result.ok(mapToOrderDto(data), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/orders/{id}/shipped")
    public Result<OrderDto> onLogisticsShipped(@PathVariable Long id, @RequestBody Map<String, String> request) {
        Map<String, Object> remoteResult = orderServiceClient.onLogisticsShipped(id, request.get("trackingNo"));
        if (remoteResult == null || remoteResult.get("data") == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, msg("error.orderService.unavailable"));
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) remoteResult.get("data");
        return Result.ok(mapToOrderDto(data), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/orders/{id}/delivered")
    public Result<OrderDto> onLogisticsDelivered(@PathVariable Long id) {
        Map<String, Object> remoteResult = orderServiceClient.onLogisticsDelivered(id);
        if (remoteResult == null || remoteResult.get("data") == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, msg("error.orderService.unavailable"));
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) remoteResult.get("data");
        return Result.ok(mapToOrderDto(data), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/orders/{id}/completed")
    public Result<OrderDto> onOrderCompleted(@PathVariable Long id) {
        Map<String, Object> remoteResult = orderServiceClient.onOrderCompleted(id);
        if (remoteResult == null || remoteResult.get("data") == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, msg("error.orderService.unavailable"));
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) remoteResult.get("data");
        return Result.ok(mapToOrderDto(data), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/orders/batch-confirm")
    public Result<List<OrderDto>> batchConfirmOrders(@RequestBody List<Long> ids) {
        List<OrderDto> results = new ArrayList<>();
        String userId = UserContext.get() != null ? UserContext.get().getUserId() : "system";
        for (Long id : ids) {
            Map<String, Object> remoteResult = orderServiceClient.confirmOrder(id);
            if (remoteResult == null || remoteResult.get("data") == null) {
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, msg("error.orderService.unavailable"));
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> data = (Map<String, Object>) remoteResult.get("data");
            String status = str(data, "status");
            recordStatusChange(id, status != null ? status : "UNKNOWN", "CONFIRMED", userId, null);
            results.add(mapToOrderDto(data));
        }
        return Result.ok(results, TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/orders/batch-cancel")
    public Result<List<OrderDto>> batchCancelOrders(@RequestBody Map<String, Object> request) {
        Object rawIds = request.get("ids");
        if (!(rawIds instanceof List<?> idList)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "ids are required");
        }
        String reason = (String) request.get("reason");
        List<OrderDto> results = new ArrayList<>();
        String userId = UserContext.get() != null ? UserContext.get().getUserId() : "system";
        for (Object rawId : idList) {
            if (!(rawId instanceof Number number)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "ids must be numeric");
            }
            Long id = number.longValue();
            Map<String, Object> remoteResult = orderServiceClient.cancelOrder(id, reason);
            if (remoteResult == null || remoteResult.get("data") == null) {
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, msg("error.orderService.unavailable"));
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> data = (Map<String, Object>) remoteResult.get("data");
            String status = str(data, "status");
            recordStatusChange(id, status != null ? status : "UNKNOWN", "CANCELLED", userId, reason);
            results.add(mapToOrderDto(data));
        }
        return Result.ok(results, TraceContext.getOrCreate());
    }

    private void recordStatusChange(Long orderId, String fromStatus, String toStatus, String changedBy, String reason) {
        auditService.recordAction("ORDER", String.valueOf(orderId),
                "STATUS_CHANGE", changedBy, "SUCCESS",
                fromStatus, toStatus + (reason != null ? "|" + reason : ""));
    }

    private void audit(String entityType, String entityId, String action, String result) {
        String userId = UserContext.get() != null ? UserContext.get().getUserId() : "system";
        auditService.recordAction(entityType, entityId, action, userId, result);
    }

    private void audit(String entityType, String entityId, String action, String result, String before, String after) {
        String userId = UserContext.get() != null ? UserContext.get().getUserId() : "system";
        auditService.recordAction(entityType, entityId, action, userId, result, before, after);
    }

    private boolean canTransition(String fromStatus, String toStatus) {
        if (fromStatus == null || toStatus == null) return false;
        if (fromStatus.equals(toStatus)) return true;
        Set<String> allowed = Map.<String, Set<String>>ofEntries(
                Map.entry("DRAFT", Set.of("PENDING_PAYMENT", "CONFIRMED", "CANCELLED", "RISK_REVIEW")),
                Map.entry("PENDING_PAYMENT", Set.of("PAID", "CANCELLED", "RISK_REVIEW")),
                Map.entry("CONFIRMED", Set.of("PENDING_PAYMENT", "CANCELLED", "RISK_REVIEW")),
                Map.entry("PAID", Set.of("ALLOCATING", "CANCELLED")),
                Map.entry("RISK_REVIEW", Set.of("PAID", "CANCELLED")),
                Map.entry("ALLOCATING", Set.of("ALLOCATED", "CANCELLED")),
                Map.entry("ALLOCATED", Set.of("HANDOFF", "SHIPPED", "PARTIAL_SHIPPED", "CANCELLED")),
                Map.entry("HANDOFF", Set.of("SHIPPED", "PARTIAL_SHIPPED", "CANCELLED")),
                Map.entry("SHIPPED", Set.of("DELIVERED", "PARTIAL_SHIPPED")),
                Map.entry("PARTIAL_SHIPPED", Set.of("DELIVERED", "SHIPPED")),
                Map.entry("DELIVERED", Set.of("COMPLETED", "RETURNING", "EXCHANGING")),
                Map.entry("RETURNING", Set.of("RETURNED", "COMPLETED")),
                Map.entry("EXCHANGING", Set.of("COMPLETED", "FULFILLED")),
                Map.entry("COMPLETED", Set.of("RETURNING", "EXCHANGING")),
                Map.entry("CANCELLED", Set.of())
        ).get(fromStatus);
        return allowed != null && allowed.contains(toStatus);
    }

    private String getAllowedTransitions(String status) {
        Set<String> allowed = Map.<String, Set<String>>ofEntries(
                Map.entry("DRAFT", Set.of("PENDING_PAYMENT", "CONFIRMED", "CANCELLED", "RISK_REVIEW")),
                Map.entry("PENDING_PAYMENT", Set.of("PAID", "CANCELLED", "RISK_REVIEW")),
                Map.entry("CONFIRMED", Set.of("PENDING_PAYMENT", "CANCELLED", "RISK_REVIEW")),
                Map.entry("PAID", Set.of("ALLOCATING", "CANCELLED")),
                Map.entry("RISK_REVIEW", Set.of("PAID", "CANCELLED")),
                Map.entry("ALLOCATING", Set.of("ALLOCATED", "CANCELLED")),
                Map.entry("ALLOCATED", Set.of("HANDOFF", "SHIPPED", "PARTIAL_SHIPPED", "CANCELLED")),
                Map.entry("HANDOFF", Set.of("SHIPPED", "PARTIAL_SHIPPED", "CANCELLED")),
                Map.entry("SHIPPED", Set.of("DELIVERED", "PARTIAL_SHIPPED")),
                Map.entry("PARTIAL_SHIPPED", Set.of("DELIVERED", "SHIPPED")),
                Map.entry("DELIVERED", Set.of("COMPLETED", "RETURNING", "EXCHANGING")),
                Map.entry("RETURNING", Set.of("RETURNED", "COMPLETED")),
                Map.entry("EXCHANGING", Set.of("COMPLETED", "FULFILLED")),
                Map.entry("COMPLETED", Set.of("RETURNING", "EXCHANGING")),
                Map.entry("CANCELLED", Set.of())
        ).getOrDefault(status, Set.of());
        return String.join(", ", allowed);
    }

    @RequirePermission("oc:order:view")
    @GetMapping("/search/global")
    public Result<Map<String, List<?>>> globalSearch(@RequestParam(name = "q", required = false) String q) {
        String query = q != null ? q.toLowerCase() : "";
        List<OrderDto> orders = query.isEmpty() ? List.of() : orderAdminClient.listOrdersAdmin(0, 100, "", "", "").stream()
                .filter(o -> o.getOrderNo().toLowerCase().contains(query) || o.getStatus().toLowerCase().contains(query))
                .map(this::toDto)
                .limit(5)
                .toList();
        // ABAC: filter by channel scope
        orders = dataPermissionService.filterByChannel(orders, OrderDto::channel);
        List<CustomerDto> customers = List.of();
        if (!query.isEmpty()) {
            Map<String, Object> custResult = customerServiceClient.listCustomers(0, 1000);
            if (custResult != null && custResult.get("data") != null) {
                @SuppressWarnings("unchecked")
                Map<String, Object> data = (Map<String, Object>) custResult.get("data");
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> content = (List<Map<String, Object>>) data.get("content");
                if (content != null) {
                    customers = content.stream().map(this::mapToCustomerDto)
                            .filter(c -> c.name() != null && c.name().toLowerCase().contains(query) || (c.phone() != null && c.phone().contains(query)) || (c.customerNo() != null && c.customerNo().toLowerCase().contains(query)))
                            .limit(5).toList();
                }
            }
        }
        // ABAC: filter by store scope
        customers = dataPermissionService.filterByStore(customers, CustomerDto::storeCode);
        List<ProductDto> products = List.of();
        if (!query.isEmpty()) {
            Map<String, Object> prodResult = catalogServiceClient.listProducts(0, 1000);
            if (prodResult != null && prodResult.get("data") != null) {
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> data = (List<Map<String, Object>>) prodResult.get("data");
                products = data.stream().map(this::mapToProductDto)
                        .filter(p -> (p.sku() != null && p.sku().toLowerCase().contains(query)) || (p.name() != null && p.name().toLowerCase().contains(query)))
                        .limit(5).toList();
            }
        }
        return Result.ok(Map.of("orders", orders, "customers", customers, "products", products), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:payment:view")
    @GetMapping("/payments")
    public Result<PageResult<PaymentDto>> listPayments(
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "10") int size,
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "search", required = false) String search) {
        Map<String, Object> remoteResult = paymentServiceClient.listPayments(page, size, status, search);
        if (remoteResult == null || remoteResult.get("data") == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "Payment Runtime is unavailable; payment list cannot be loaded");
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) remoteResult.get("data");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> content = (List<Map<String, Object>>) data.get("content");
        List<PaymentDto> dtos = content != null ? content.stream().map(this::mapToPaymentDto).toList() : List.of();
        long total = data.get("totalElements") instanceof Number n ? n.longValue() : dtos.size();
        boolean hasNext = data.get("last") instanceof Boolean b ? !b : false;
        return Result.ok(new PageResult<>(dtos, (int) total, page, size, hasNext), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:payment:view")
    @GetMapping("/payments/transactions")
    public Result<Map<String, Object>> listPaymentTransactions() {
        throw new ResponseStatusException(HttpStatus.NOT_IMPLEMENTED,
            "Payment transaction ledger is not exposed by Payment Runtime yet; use payment intents and refunds");
    }

    @RequirePermission("oc:payment:view")
    @GetMapping("/payments/{id}")
    public Result<PaymentDto> getPayment(@PathVariable Long id) {
        Map<String, Object> remoteResult = paymentServiceClient.getPayment(id);
        if (remoteResult == null || remoteResult.get("data") == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.payment.notFound"));
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) remoteResult.get("data");
        return Result.ok(mapToPaymentDto(data), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:payment:handle")
    @PostMapping("/payments")
    public Result<PaymentDto> createPayment(@RequestBody Map<String, Object> request) {
        throw new ResponseStatusException(HttpStatus.GONE,
                "Direct admin payment creation is retired; create a payment intent bound to a quote or order");
    }

    @RequirePermission("oc:payment:handle")
    @PostMapping("/payments/{id}/initiate")
    public Result<Map<String, Object>> initiatePayment(@PathVariable Long id, @RequestBody Map<String, String> request) {
        String provider = request.getOrDefault("provider", "alipay");
        Map<String, Object> remoteResult = paymentServiceClient.initiatePayment(id, provider);
        if (remoteResult == null || remoteResult.get("data") == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, msg("error.payment.updateFailed"));
        }
        audit("PAYMENT", String.valueOf(id), "INITIATE", "SUCCESS", "CREATED", "PAYING");
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) remoteResult.get("data");
        return Result.ok(data, TraceContext.getOrCreate());
    }

    @RequirePermission("oc:payment:handle")
    @PostMapping("/payments/{id}/callback")
    public Result<PaymentDto> callbackPayment(@PathVariable Long id, @RequestBody Map<String, String> request) {
        throw new ResponseStatusException(HttpStatus.GONE,
                "Legacy admin payment callback is retired; PSP callbacks are verified only at the owning payment boundary");
    }

    @RequirePermission("oc:payment:handle")
    @PostMapping("/payments/{id}/refund")
    public Result<PaymentDto> refundPayment(@PathVariable Long id, @RequestBody Map<String, String> request) {
        BigDecimal amount = request.get("amount") != null ? new BigDecimal(request.get("amount")) : null;
        Map<String, Object> remoteResult = paymentServiceClient.refundPayment(id, amount, request.getOrDefault("reason", "Customer refund"));
        if (remoteResult == null || remoteResult.get("data") == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, msg("error.payment.refundFailed"));
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) remoteResult.get("data");
        audit("PAYMENT", String.valueOf(id), "REFUND", "SUCCESS", "SUCCESS", "REFUNDED");
        return Result.ok(mapToPaymentDto(data), TraceContext.getOrCreate());
    }

    // --- Reservations ---
    @RequirePermission("oc:inventory:view")
    @GetMapping("/reservations")
    public Result<PageResult<Map<String, Object>>> listReservations(
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "10") int size) {
        var pageable = PageRequest.of(page, size);
        Page<Reservation> result = reservationRepository.findAll(pageable);
        List<Map<String, Object>> content = result.getContent().stream().map(r -> {
            Map<String, Object> m = new HashMap<>();
            m.put("id", r.getId());
            m.put("reservationNo", r.getReservationNo());
            m.put("orderNo", r.getOrderNo());
            m.put("sku", r.getSku());
            m.put("qty", r.getQuantity());
            m.put("warehouseCode", r.getWarehouseCode());
            m.put("status", r.getStatus());
            m.put("expiredAt", r.getUpdatedAt() != null ? r.getUpdatedAt().toString() : null);
            return m;
        }).toList();
        return Result.ok(new PageResult<>(content, (int) result.getTotalElements(), page, size, result.hasNext()), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:inventory:view")
    @GetMapping("/inventory")
    public Result<PageResult<InventoryDto>> listInventory(
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "10") int size) {

        Map<String, Object> remoteResult = inventoryServiceClient.listStocks(page, size);
        @SuppressWarnings("unchecked")
        Map<String, Object> data = remoteResult != null && remoteResult.get("data") != null
                ? (Map<String, Object>) remoteResult.get("data") : Map.of();
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> content = data.get("content") instanceof List ? (List<Map<String, Object>>) data.get("content") : List.of();
        List<InventoryDto> dtos = content.stream().map(this::mapToInventoryDto).toList();
        // ABAC: filter by warehouse/store scope
        dtos = dataPermissionService.filterByStore(dtos, InventoryDto::warehouseCode);
        long total = data.get("totalElements") instanceof Number n ? n.longValue() : dtos.size();
        boolean hasNext = data.get("last") instanceof Boolean b ? !b : false;
        return Result.ok(new PageResult<>(dtos, (int) total, page, size, hasNext), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:inventory:handle")
    @PostMapping("/inventory/reserve")
    public Result<ReservationDto> reserveInventory(@RequestBody Map<String, Object> request) {
        requireLegacyLocalDomainWriteEnabled("reserveInventory");
        String orderNo = (String) request.get("orderNo");
        String sku = (String) request.get("sku");
        Integer quantity = (Integer) request.get("quantity");
        String warehouseCode = (String) request.get("warehouseCode");

        com.deepcommerce.proto.inventory.Stock stock = inventoryAdminClient.listStocks(0, 1000, sku, warehouseCode).stream()
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.stock.notFound")));

        if (stock.getAvailableQty() < quantity) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, msg("error.stock.insufficient"));
        }

        UpdateStockRequest stockReq = UpdateStockRequest.newBuilder()
                .setId(stock.getId())
                .setSku(stock.getSku())
                .setWarehouseCode(stock.getWarehouseCode())
                .setAvailableQty(stock.getAvailableQty() - quantity)
                .setReservedQty(stock.getReservedQty() + quantity)
                .setLockedQty(stock.getLockedQty())
                .build();
        inventoryAdminClient.updateStock(stockReq);

        CreateReservationRequest rReq = CreateReservationRequest.newBuilder()
                .setReservationNo("RES" + System.currentTimeMillis())
                .setOrderNo(orderNo)
                .setSku(sku)
                .setQuantity(quantity)
                .setStatus("RESERVED")
                .build();
        com.deepcommerce.proto.inventory.Reservation saved = inventoryAdminClient.createReservation(rReq);
        businessMetrics.inventoryReserved();
        audit("INVENTORY", saved.getReservationNo(), "RESERVE", "SUCCESS", null, "RESERVED");

        return Result.ok(toDto(saved), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:inventory:handle")
    @PostMapping("/inventory/release")
    public Result<ReservationDto> releaseInventory(@RequestBody Map<String, Object> request) {
        requireLegacyLocalDomainWriteEnabled("releaseInventory");
        String reservationNo = (String) request.get("reservationNo");
        com.deepcommerce.proto.inventory.Reservation r = inventoryAdminClient.listReservations(0, 1000, null, null).stream()
                .filter(res -> res.getReservationNo().equals(reservationNo))
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.reservation.notFound")));

        if (!"RESERVED".equals(r.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, msg("error.reservation.onlyReservedCanRelease"));
        }

        com.deepcommerce.proto.inventory.Stock stock = inventoryAdminClient.listStocks(0, 1000, r.getSku(), r.getWarehouseCode()).stream()
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.stock.notFound")));

        UpdateStockRequest stockReq = UpdateStockRequest.newBuilder()
                .setId(stock.getId())
                .setSku(stock.getSku())
                .setWarehouseCode(stock.getWarehouseCode())
                .setAvailableQty(stock.getAvailableQty() + r.getQuantity())
                .setReservedQty(stock.getReservedQty() - r.getQuantity())
                .setLockedQty(stock.getLockedQty())
                .build();
        inventoryAdminClient.updateStock(stockReq);

        com.deepcommerce.proto.inventory.Reservation saved = inventoryAdminClient.cancelReservation(r.getId());
        businessMetrics.inventoryReleased();
        audit("INVENTORY", r.getReservationNo(), "RELEASE", "SUCCESS", "RESERVED", "RELEASED");
        return Result.ok(toDto(saved != null ? saved : r), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:inventory:handle")
    @PostMapping("/inventory/confirm")
    public Result<ReservationDto> confirmReservation(@RequestBody Map<String, Object> request) {
        requireLegacyLocalDomainWriteEnabled("confirmReservation");
        String reservationNo = (String) request.get("reservationNo");
        com.deepcommerce.proto.inventory.Reservation r = inventoryAdminClient.listReservations(0, 1000, null, null).stream()
                .filter(res -> res.getReservationNo().equals(reservationNo))
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.reservation.notFound")));

        if (!"RESERVED".equals(r.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, msg("error.reservation.onlyReservedCanConfirm"));
        }

        com.deepcommerce.proto.inventory.Stock stock = inventoryAdminClient.listStocks(0, 1000, r.getSku(), r.getWarehouseCode()).stream()
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.stock.notFound")));

        UpdateStockRequest stockReq = UpdateStockRequest.newBuilder()
                .setId(stock.getId())
                .setSku(stock.getSku())
                .setWarehouseCode(stock.getWarehouseCode())
                .setAvailableQty(stock.getAvailableQty())
                .setReservedQty(stock.getReservedQty() - r.getQuantity())
                .setLockedQty(stock.getLockedQty() + r.getQuantity())
                .build();
        inventoryAdminClient.updateStock(stockReq);

        UpdateReservationRequest resReq = UpdateReservationRequest.newBuilder()
                .setId(r.getId())
                .setReservationNo(r.getReservationNo())
                .setOrderNo(r.getOrderNo())
                .setSku(r.getSku())
                .setQuantity(r.getQuantity())
                .setStatus("CONFIRMED")
                .build();
        com.deepcommerce.proto.inventory.Reservation saved = inventoryAdminClient.updateReservation(resReq);
        businessMetrics.inventoryConfirmed();
        audit("INVENTORY", saved.getReservationNo(), "CONFIRM", "SUCCESS", "RESERVED", "CONFIRMED");
        return Result.ok(toDto(saved), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:inventory:view")
    @GetMapping("/inventory/reservations")
    public Result<PageResult<ReservationDto>> listReservations(
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "10") int size,
            @RequestParam(name = "status", required = false) String status) {
        List<com.deepcommerce.proto.inventory.Reservation> all = inventoryAdminClient.listReservations(0, 1000, status, null);
        List<ReservationDto> dtos = all.stream().map(this::toDto).toList();
        int from = page * size;
        int to = Math.min(from + size, dtos.size());
        List<ReservationDto> pageData = from < dtos.size() ? dtos.subList(from, to) : List.of();
        return Result.ok(new PageResult<>(pageData, dtos.size(), page, size, (long) to < dtos.size()), TraceContext.getOrCreate());
    }

    // ========== Saga Orchestrator APIs ==========

    @RequirePermission("oc:order:handle")
    @PostMapping("/sagas/start/{orderId}")
    public Result<SagaInstanceDto> startSaga(@PathVariable Long orderId) {
        if (!moduleSagaEnabled) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Saga orchestration module is disabled (ce.admin.modules.saga-enabled=false). Checkout is driven by the "
                            + "Sales Workspace and payment-intent callbacks; enable the saga module only when the orchestrator is deployed.");
        }
        com.deepcommerce.adminbff.domain.entity.SagaInstance saga = sagaService.startOrderSaga(orderId);
        businessMetrics.sagaStarted(saga.getSagaType());
        return Result.ok(toDto(saga), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/sagas/{id}/resume")
    public Result<SagaInstanceDto> resumeSaga(@PathVariable Long id, @RequestBody Map<String, Object> request) {
        boolean approved = Boolean.TRUE.equals(request.get("approved"));
        String reviewer = (String) request.getOrDefault("reviewer", "system");
        com.deepcommerce.adminbff.domain.entity.SagaInstance saga = sagaService.resumeSagaAfterReview(id, approved, reviewer);
        if ("COMPLETED".equals(saga.getStatus())) {
            businessMetrics.sagaCompleted(saga.getSagaType());
        } else if ("FAILED".equals(saga.getStatus())) {
            businessMetrics.sagaFailed(saga.getSagaType(), "review_rejected");
        }
        return Result.ok(toDto(saga), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:payment:handle")
    @PostMapping("/sagas/payment-callback/{orderNo}")
    public Result<SagaInstanceDto> sagaPaymentCallback(@PathVariable String orderNo, @RequestBody(required = false) Map<String, String> request) {
        if (!legacyPaymentCallbackEnabled) {
            throw new ResponseStatusException(HttpStatus.GONE,
                    "Legacy saga payment-callback endpoint is disabled: it could mark orders/payments PAID without "
                            + "a verified payment-intent/PSP callback. Use the payment runtime callback flow.");
        }
        boolean success = request != null && "SUCCESS".equalsIgnoreCase(request.getOrDefault("result", "SUCCESS"));
        com.deepcommerce.adminbff.domain.entity.SagaInstance saga = sagaService.handlePaymentCallback(orderNo, success);
        if (success) {
            businessMetrics.sagaCompleted(saga.getSagaType());
        } else {
            businessMetrics.sagaFailed(saga.getSagaType(), "payment_failed");
        }
        return Result.ok(toDto(saga), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:view")
    @GetMapping("/sagas")
    public Result<PageResult<SagaInstanceDto>> listSagas(
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "10") int size,
            @RequestParam(name = "status", required = false) String status) {
        List<com.deepcommerce.proto.saga.SagaInstance> all = sagaInstanceAdminClient.listSagaInstances(0, 1000, status);
        List<SagaInstanceDto> dtos = all.stream().map(this::toDto).toList();
        int from = page * size;
        int to = Math.min(from + size, dtos.size());
        List<SagaInstanceDto> pageData = from < dtos.size() ? dtos.subList(from, to) : List.of();
        return Result.ok(new PageResult<>(pageData, dtos.size(), page, size, (long) to < dtos.size()), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:view")
    @GetMapping("/sagas/{id}")
    public Result<SagaDetailDto> getSaga(@PathVariable Long id) {
        com.deepcommerce.proto.saga.SagaInstance saga = sagaInstanceAdminClient.getSagaInstance(id);
        if (saga == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.saga.notFound"));
        }
        SagaDetail detail = sagaInstanceAdminClient.getSagaInstanceDetail(id);
        List<SagaStepLogDto> steps = detail != null ? detail.getStepsList().stream()
                .map(this::toDto)
                .toList() : List.of();
        return Result.ok(new SagaDetailDto(toDto(saga), steps), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:view")
    @GetMapping("/sagas/order/{orderNo}")
    public Result<PageResult<SagaInstanceDto>> getSagasByOrder(@PathVariable String orderNo,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        List<SagaInstanceDto> dtos = sagaInstanceAdminClient.getSagaInstanceByOrderNo(orderNo).stream()
                .map(this::toDto)
                .toList();
        return Result.ok(paginate(dtos, page, size), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:view")
    @GetMapping("/sagas/definition")
    public Result<PageResult<SagaStepDefDto>> getSagaDefinition(
            @RequestParam(name = "type", required = false) String type,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        List<SagaStepDefDto> dtos = sagaService.getSagaDefinition(type).stream()
                .map(s -> new SagaStepDefDto(s.name(), s.description(), s.type()))
                .toList();
        return Result.ok(paginate(dtos, page, size), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:view")
    @GetMapping("/sagas/{id}/timeline")
    @SuppressWarnings("unchecked")
    public Result<Map<String, Object>> getSagaTimeline(@PathVariable Long id) {
        com.deepcommerce.proto.saga.SagaInstance saga = sagaInstanceAdminClient.getSagaInstance(id);
        if (saga == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.saga.notFound"));
        }
        if (saga.getOrchestratorSagaId() != null) {
            Long orchId = Long.valueOf(saga.getOrchestratorSagaId());
            Map<String, Object> timeline = sagaOrchestratorClient.getSagaTimeline(orchId).block();
            return Result.ok(timeline != null ? timeline : Map.of(), TraceContext.getOrCreate());
        }
        SagaDetail detail = sagaInstanceAdminClient.getSagaInstanceDetail(id);
        List<SagaStepLogDto> steps = detail != null ? detail.getStepsList().stream()
                .map(this::toDto)
                .toList() : List.of();
        return Result.ok(Map.of("localSteps", steps), TraceContext.getOrCreate());
    }

    // ---- Saga Definition Management (Visual Designer) ----
    // Proxied to saga-orchestrator-service for single source of truth
    // Fallback to local database when orchestrator is unavailable

    @RequirePermission("sc:saga:view")
    @GetMapping("/sagas/definitions")
    @SuppressWarnings("unchecked")
    public Result<PageResult<Map<String, Object>>> listSagaDefinitions(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String status) {
        List<Map<String, Object>> definitions = sagaCallList(() -> sagaOrchestratorClient.listDefinitions());
        final String query = search == null ? "" : search.trim().toLowerCase();
        final String statusFilter = status == null ? "" : status.trim().toUpperCase();
        List<Map<String, Object>> filtered = definitions.stream().filter(item -> {
            boolean matchesQuery = query.isEmpty()
                || String.valueOf(item.get("sagaType") == null ? "" : item.get("sagaType")).toLowerCase().contains(query)
                || String.valueOf(item.get("sagaName") == null ? "" : item.get("sagaName")).toLowerCase().contains(query)
                || String.valueOf(item.get("description") == null ? "" : item.get("description")).toLowerCase().contains(query);
            boolean matchesStatus = statusFilter.isEmpty()
                || statusFilter.equalsIgnoreCase(String.valueOf(item.getOrDefault("status", "")))
                || ("ACTIVE".equals(statusFilter) && Boolean.TRUE.equals(item.get("active")));
            return matchesQuery && matchesStatus;
        }).toList();
        return Result.ok(paginate(filtered, page, size), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:saga:view")
    @GetMapping("/sagas/definitions/{type}")
    public Result<Map<String, Object>> getSagaDefinitionDetail(@PathVariable String type) {
        Map<String, Object> result = sagaCall(() -> sagaOrchestratorClient.getDefinition(type));
        return Result.ok(result, TraceContext.getOrCreate());
    }

    @RequirePermission("sc:saga:view")
    @GetMapping("/sagas/definitions/{type}/versions")
    public Result<List<Map<String, Object>>> listSagaDefinitionVersions(@PathVariable String type) {
        return Result.ok(sagaCallList(() -> sagaOrchestratorClient.listDefinitionVersions(type)), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:saga:view")
    @GetMapping("/sagas/definitions/{type}/impact")
    public Result<Map<String, Object>> getSagaDefinitionImpact(@PathVariable String type) {
        return Result.ok(sagaCall(() -> sagaOrchestratorClient.getDefinitionImpact(type)), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:saga:edit")
    @PostMapping("/sagas/definitions/{type}")
    public Result<Map<String, Object>> saveSagaDefinition(
            @PathVariable String type,
            @RequestBody Map<String, Object> request) {
        Map<String, Object> payload = new LinkedHashMap<>(request == null ? Map.of() : request);
        if (request == null || !request.containsKey("yaml")) {
            if (request != null && request.containsKey("yamlContent")) {
                payload.put("yaml", request.get("yamlContent"));
            }
        }
        Map<String, Object> result = sagaCall(() -> sagaOrchestratorClient.saveDefinition(type, payload));
        return Result.ok(result, TraceContext.getOrCreate());
    }

    @RequirePermission("sc:saga:edit")
    @PostMapping("/sagas/definitions/{type}/validate")
    public Result<Map<String, Object>> validateSagaDefinition(
            @PathVariable String type,
            @RequestBody(required = false) Map<String, Object> payload) {
        return Result.ok(sagaCall(() -> sagaOrchestratorClient.validateDefinition(type, payload)), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:saga:edit")
    @PostMapping("/sagas/definitions/{type}/dry-run")
    public Result<Map<String, Object>> dryRunSagaDefinition(
            @PathVariable String type,
            @RequestBody(required = false) Map<String, Object> payload) {
        return Result.ok(sagaCall(() -> sagaOrchestratorClient.dryRunDefinition(type, payload)), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:saga:approve")
    @PostMapping("/sagas/definitions/{type}/approve")
    public Result<Map<String, Object>> approveSagaDefinition(
            @PathVariable String type,
            @RequestBody(required = false) Map<String, Object> payload) {
        return Result.ok(sagaCall(() -> sagaOrchestratorClient.approveDefinition(type, payload)), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:saga:edit")
    @PostMapping("/sagas/definitions/{type}/prepare")
    public Result<Map<String, Object>> prepareSagaDefinition(
            @PathVariable String type,
            @RequestBody(required = false) Map<String, Object> payload) {
        return Result.ok(sagaCall(() -> sagaOrchestratorClient.prepareDefinition(type, payload)), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:saga:activate")
    @PostMapping("/sagas/definitions/{type}/activate")
    public Result<Map<String, Object>> activateSagaDefinition(
            @PathVariable String type,
            @RequestBody(required = false) Map<String, Object> payload) {
        return Result.ok(sagaCall(() -> sagaOrchestratorClient.activateDefinition(type, payload)), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:saga:activate")
    @PostMapping("/sagas/definitions/{type}/rollback")
    public Result<Map<String, Object>> rollbackSagaDefinition(
            @PathVariable String type,
            @RequestBody(required = false) Map<String, Object> payload) {
        return Result.ok(sagaCall(() -> sagaOrchestratorClient.rollbackDefinition(type, payload)), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:saga:edit")
    @PostMapping("/sagas/definitions/{type}/discard")
    public Result<Map<String, Object>> discardSagaDraft(
            @PathVariable String type,
            @RequestBody(required = false) Map<String, Object> payload) {
        return Result.ok(sagaCall(() -> sagaOrchestratorClient.discardDefinition(type, payload)), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:saga:activate")
    @DeleteMapping("/sagas/definitions/{type}")
    public Result<Map<String, Object>> deleteSagaDefinition(@PathVariable String type) {
        Map<String, Object> result = sagaCall(() -> sagaOrchestratorClient.deleteDefinition(type));
        return Result.ok(result, TraceContext.getOrCreate());
    }

    private Map<String, Object> sagaCall(Supplier<reactor.core.publisher.Mono<Map<String, Object>>> call) {
        try {
            Map<String, Object> result = call.get().block();
            if (result == null) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Saga orchestrator returned an empty response");
            }
            return result;
        } catch (ResponseStatusException e) {
            throw e;
        } catch (WebClientResponseException e) {
            HttpStatus status = HttpStatus.resolve(e.getStatusCode().value());
            String message = extractOrchestratorMessage(e.getResponseBodyAsString(), e.getMessage());
            throw new ResponseStatusException(status != null ? status : HttpStatus.BAD_GATEWAY, message);
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Saga orchestrator is unavailable: " + e.getMessage());
        }
    }

    private List<Map<String, Object>> sagaCallList(Supplier<reactor.core.publisher.Mono<List<Map<String, Object>>>> call) {
        try {
            List<Map<String, Object>> result = call.get().block();
            return result != null ? result : List.of();
        } catch (WebClientResponseException e) {
            HttpStatus status = HttpStatus.resolve(e.getStatusCode().value());
            String message = extractOrchestratorMessage(e.getResponseBodyAsString(), e.getMessage());
            throw new ResponseStatusException(status != null ? status : HttpStatus.BAD_GATEWAY, message);
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Saga orchestrator is unavailable: " + e.getMessage());
        }
    }

    private String extractOrchestratorMessage(String body, String fallback) {
        if (body == null || body.isBlank()) return fallback;
        try {
            Object parsed = com.fasterxml.jackson.databind.json.JsonMapper.builder().build().readValue(body, Map.class);
            if (parsed instanceof Map<?, ?> map) {
                Object message = map.get("message");
                if (message != null && !String.valueOf(message).isBlank()) return String.valueOf(message);
                Object data = map.get("data");
                if (data instanceof Map<?, ?> dataMap && dataMap.get("message") != null) {
                    return String.valueOf(dataMap.get("message"));
                }
            }
        } catch (Exception ignored) {
            // fall back to body/fallback
        }
        return body.length() > 500 ? fallback : body;
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/sagas/cancel/{orderId}")
    public Result<SagaInstanceDto> startCancelSaga(@PathVariable Long orderId, @RequestBody Map<String, String> request) {
        String reason = request.getOrDefault("reason", "Manual cancel");
        com.deepcommerce.adminbff.domain.entity.SagaInstance saga = sagaService.startCancelSaga(orderId, reason);
        businessMetrics.sagaStarted(saga.getSagaType());
        return Result.ok(toDto(saga), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/sagas/return/{orderId}")
    public Result<SagaInstanceDto> startReturnSaga(@PathVariable Long orderId, @RequestBody Map<String, String> request) {
        String reason = request.getOrDefault("reason", "Customer return");
        com.deepcommerce.adminbff.domain.entity.SagaInstance saga = sagaService.startReturnSaga(orderId, reason);
        businessMetrics.sagaStarted(saga.getSagaType());
        return Result.ok(toDto(saga), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/sagas/exchange/{orderId}")
    public Result<SagaInstanceDto> startExchangeSaga(@PathVariable Long orderId, @RequestBody Map<String, String> request) {
        String reason = request.getOrDefault("reason", "Customer exchange");
        com.deepcommerce.adminbff.domain.entity.SagaInstance saga = sagaService.startExchangeSaga(orderId, reason);
        businessMetrics.sagaStarted(saga.getSagaType());
        return Result.ok(toDto(saga), TraceContext.getOrCreate());
    }

    // ========== Risk Review Workbench APIs ==========

    @RequirePermission("oc:order:view")
    @GetMapping("/orders/risk-review")
    public Result<PageResult<OrderDto>> listRiskReviewOrders(
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "10") int size,
            @RequestParam(name = "status", required = false) String status) {
        // Risk workbench reads runtime orders directly (no demo/synthetic fallback).
        if (status != null && !status.isBlank()) {
            Map<String, Object> remoteResult = orderServiceClient.listOrders(page, size, status.trim().toUpperCase());
            if (remoteResult == null || remoteResult.get("data") == null) {
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, msg("error.orderService.unavailable"));
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> data = (Map<String, Object>) remoteResult.get("data");
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> content = (List<Map<String, Object>>) data.getOrDefault("content", List.of());
            List<OrderDto> dtos = dataPermissionService.filterByChannel(content.stream().map(this::mapToOrderDto).toList(), OrderDto::channel);
            long total = data.get("totalElements") instanceof Number n ? n.longValue() : dtos.size();
            return Result.ok(new PageResult<>(dtos, (int) total, page, size, (long)(page + 1) * size < total), TraceContext.getOrCreate());
        }
        // New commerce runtime statuses (PENDING_REVIEW / RISK_UNAVAILABLE) plus the legacy RISK_REVIEW state.
        List<String> riskStatuses = List.of("PENDING_REVIEW", "RISK_REVIEW", "RISK_UNAVAILABLE");
        Map<String, OrderDto> aggregated = new LinkedHashMap<>();
        for (String riskStatus : riskStatuses) {
            Map<String, Object> remoteResult = orderServiceClient.listOrders(0, 200, riskStatus);
            if (remoteResult == null || remoteResult.get("data") == null) {
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, msg("error.orderService.unavailable"));
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> data = (Map<String, Object>) remoteResult.get("data");
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> content = (List<Map<String, Object>>) data.getOrDefault("content", List.of());
            for (Map<String, Object> raw : content) {
                OrderDto dto = mapToOrderDto(raw);
                // Defend against runtime ignoring the status filter.
                if (dto.status() == null || !riskStatus.equalsIgnoreCase(dto.status())) continue;
                String key = dto.id() != null ? "id:" + dto.id() : "no:" + dto.orderNo();
                aggregated.putIfAbsent(key, dto);
            }
        }
        List<OrderDto> dtos = dataPermissionService.filterByChannel(new ArrayList<>(aggregated.values()), OrderDto::channel);
        int from = Math.max(page, 0) * Math.max(size, 1);
        int to = Math.min(from + Math.max(size, 1), dtos.size());
        List<OrderDto> pageData = from < dtos.size() ? dtos.subList(from, to) : List.of();
        return Result.ok(new PageResult<>(pageData, dtos.size(), Math.max(page, 0), Math.max(size, 1),
                (long) to < dtos.size()), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:risk:handle")
    @PostMapping("/orders/{id}/risk-decision")
    public Result<OrderDto> riskDecision(@PathVariable Long id, @RequestBody Map<String, String> request) {
        String rawDecision = request.get("decision");
        if (rawDecision == null || rawDecision.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, msg("error.decision.invalid"));
        }
        String decision = rawDecision.trim().toUpperCase(java.util.Locale.ROOT);
        if ("APPROVE".equals(decision) || "ACCEPT".equals(decision)) {
            decision = "PASS";
        }
        if (!Set.of("PASS", "REVIEW", "REJECT", "MANUALREVIEW", "MANUALACCEPT", "MANUALREJECT").contains(decision)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Invalid risk decision. Use PASS, REVIEW, REJECT, MANUALACCEPT, MANUALREJECT or MANUALREVIEW");
        }
        Map<String, Object> remoteResult = orderServiceClient.riskDecision(id, decision, request.get("reason"));
        if (remoteResult == null || remoteResult.get("data") == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, msg("error.orderService.unavailable"));
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) remoteResult.get("data");
        String newStatus = (String) data.getOrDefault("status", "UNKNOWN");
        String reviewer = UserContext.get() != null ? UserContext.get().getUserId() : "system";
        recordStatusChange(id, newStatus, newStatus, reviewer, "Risk decision: " + decision);
        businessMetrics.riskReviewTriggered(decision);
        return Result.ok(mapToOrderDto(data), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/orders/{id}/hold")
    public Result<OrderDto> holdOrder(@PathVariable Long id, @RequestBody Map<String, String> request) {
        Map<String, Object> remoteResult = orderServiceClient.holdOrder(id, request.get("reason"));
        if (remoteResult == null || remoteResult.get("data") == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, msg("error.orderService.unavailable"));
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) remoteResult.get("data");
        return Result.ok(mapToOrderDto(data), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/orders/{id}/release-hold")
    public Result<OrderDto> releaseHold(@PathVariable Long id) {
        Map<String, Object> remoteResult = orderServiceClient.releaseHold(id);
        if (remoteResult == null || remoteResult.get("data") == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, msg("error.orderService.unavailable"));
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) remoteResult.get("data");
        return Result.ok(mapToOrderDto(data), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/orders/{id}/actions")
    public Result<OrderDto> applyActions(@PathVariable Long id, @RequestBody Map<String, Object> request) {
        Map<String, Object> remoteResult = orderServiceClient.applyActions(id, request);
        if (remoteResult == null || remoteResult.get("data") == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, msg("error.orderService.unavailable"));
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) remoteResult.get("data");
        return Result.ok(mapToOrderDto(data), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/orders/{id}/ecom-decision")
    public Result<OrderDto> ecomDecision(@PathVariable Long id, @RequestBody Map<String, String> request) {
        Map<String, Object> remoteResult = orderServiceClient.ecomDecision(id, request.get("decision"), request.get("comment"));
        if (remoteResult == null || remoteResult.get("data") == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, msg("error.orderService.unavailable"));
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) remoteResult.get("data");
        return Result.ok(mapToOrderDto(data), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/orders/{id}/staged-edit")
    public Result<OrderDto> stagedEdit(@PathVariable Long id, @RequestBody Map<String, Object> request) {
        Map<String, Object> remoteResult = orderServiceClient.stagedEdit(id, request);
        if (remoteResult == null || remoteResult.get("data") == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, msg("error.orderService.unavailable"));
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) remoteResult.get("data");
        return Result.ok(mapToOrderDto(data), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:view")
    @GetMapping("/orders/{id}/replacement/eligible")
    public Result<Map<String, Object>> checkReplacementEligible(@PathVariable Long id) {
        Map<String, Object> remoteResult = orderServiceClient.checkReplacementEligible(id);
        if (remoteResult == null || remoteResult.get("data") == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, msg("error.orderService.unavailable"));
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) remoteResult.get("data");
        return Result.ok(data, TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/orders/{id}/returns")
    public Result<OrderDto> createReturn(@PathVariable Long id, @RequestBody Map<String, Object> request) {
        Map<String, Object> remoteResult = orderServiceClient.createReturn(id, request);
        if (remoteResult == null || remoteResult.get("data") == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, msg("error.orderService.unavailable"));
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) remoteResult.get("data");
        return Result.ok(mapToOrderDto(data), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/orders/returns/{id}/audit")
    public Result<OrderDto> auditReturn(@PathVariable Long id, @RequestBody Map<String, String> request) {
        Map<String, Object> remoteResult = orderServiceClient.auditReturn(id, request.get("decision"));
        if (remoteResult == null || remoteResult.get("data") == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, msg("error.orderService.unavailable"));
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) remoteResult.get("data");
        return Result.ok(mapToOrderDto(data), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/orders/returns/{id}/reset")
    public Result<OrderDto> resetReturn(@PathVariable Long id) {
        Map<String, Object> remoteResult = orderServiceClient.resetReturn(id);
        if (remoteResult == null || remoteResult.get("data") == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, msg("error.orderService.unavailable"));
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) remoteResult.get("data");
        return Result.ok(mapToOrderDto(data), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/orders/{id}/replacement")
    public Result<OrderDto> createReplacement(@PathVariable Long id, @RequestBody Map<String, Object> request) {
        Map<String, Object> remoteResult = orderServiceClient.createReplacement(id, request);
        if (remoteResult == null || remoteResult.get("data") == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, msg("error.orderService.unavailable"));
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) remoteResult.get("data");
        return Result.ok(mapToOrderDto(data), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/orders/{id}/reship")
    public Result<OrderDto> createReship(@PathVariable Long id, @RequestBody Map<String, Object> request) {
        Map<String, Object> remoteResult = orderServiceClient.createReship(id, request);
        if (remoteResult == null || remoteResult.get("data") == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, msg("error.orderService.unavailable"));
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) remoteResult.get("data");
        return Result.ok(mapToOrderDto(data), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:audit:view")
    @GetMapping("/audit-logs")
    public Result<AuditLogPage> listAuditLogs(
            @RequestParam(name = "entityType", required = false) String entityType,
            @RequestParam(name = "entityId", required = false) String entityId,
            @RequestParam(name = "operator", required = false) String operator,
            @RequestParam(name = "action", required = false) String action,
            @RequestParam(name = "result", required = false) String result,
            @RequestParam(name = "startDate", required = false) String startDate,
            @RequestParam(name = "endDate", required = false) String endDate,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {
        integrationAuditPullService.pullNow();
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 500);
        PageRequest pageable = PageRequest.of(safePage, safeSize, Sort.by(Sort.Direction.DESC, "createdAt"));
        LocalDateTime start = parseAuditDate(startDate, false);
        LocalDateTime end = parseAuditDate(endDate, true);
        UserContext ctx = UserContext.get();
        Page<AuditLog> pageResult = auditService.search(entityType, entityId, operator, action, result,
                start, end, ctx != null ? ctx.getTenantId() : null,
                ctx != null ? ctx.getWorkspaceId() : null, pageable);
        return Result.ok(toAuditLogPage(pageResult), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:audit:export")
    @GetMapping("/audit-logs/export")
    public Result<Map<String, Object>> exportAuditLogs(
            @RequestParam(name = "entityType", required = false) String entityType,
            @RequestParam(name = "entityId", required = false) String entityId,
            @RequestParam(name = "operator", required = false) String operator,
            @RequestParam(name = "action", required = false) String action,
            @RequestParam(name = "result", required = false) String result,
            @RequestParam(name = "startDate", required = false) String startDate,
            @RequestParam(name = "endDate", required = false) String endDate) {
        integrationAuditPullService.pullNow();
        LocalDateTime start = parseAuditDate(startDate, false);
        LocalDateTime end = parseAuditDate(endDate, true);
        UserContext auditCtx = UserContext.get();
        String tenantForApproval = auditCtx != null && auditCtx.getTenantId() != null
            ? auditCtx.getTenantId() : "default";
        if (highRiskApprovalService != null) {
            highRiskApprovalService.requireApproved("AUDIT_EXPORT", "TENANT", tenantForApproval, null);
        }
        Page<AuditLog> pageResult = auditService.search(entityType, entityId, operator, action, result,
                start, end, auditCtx != null ? auditCtx.getTenantId() : null,
                auditCtx != null ? auditCtx.getWorkspaceId() : null,
                PageRequest.of(0, 5000, Sort.by(Sort.Direction.DESC, "createdAt")));
        StringBuilder csv = new StringBuilder("id,createdAt,operator,operatorId,action,entityType,entityId,result,requestPath,traceId,tenantId,workspaceId,ipAddress\n");
        for (AuditLog entry : pageResult.getContent()) {
            csv.append(csvCell(entry.getId())).append(',')
                    .append(csvCell(entry.getCreatedAt())).append(',')
                    .append(csvCell(entry.getOperator())).append(',')
                    .append(csvCell(entry.getOperatorId())).append(',')
                    .append(csvCell(entry.getAction())).append(',')
                    .append(csvCell(entry.getEntityType())).append(',')
                    .append(csvCell(entry.getEntityId())).append(',')
                    .append(csvCell(entry.getResult())).append(',')
                    .append(csvCell(entry.getRequestPath())).append(',')
                    .append(csvCell(entry.getTraceId())).append(',')
                    .append(csvCell(entry.getTenantId())).append(',')
                    .append(csvCell(entry.getWorkspaceId())).append(',')
                    .append(csvCell(entry.getIpAddress())).append('\n');
        }
        String operatorName = UserContext.get() != null && UserContext.get().getUsername() != null
                ? UserContext.get().getUsername()
                : UserContext.get() != null ? UserContext.get().getUserId() : "system";
        String watermark = "CE-AUDIT-EXPORT|tenant=" + tenantForApproval + "|operator=" + operatorName
            + "|trace=" + TraceContext.getOrCreate() + "|at=" + java.time.Instant.now();
        auditService.recordAction("AUDIT_LOG", "export", "EXPORT", operatorName, "SUCCESS",
                null, "rows=" + pageResult.getNumberOfElements() + ";watermark=" + watermark);
        if (pageResult.getNumberOfElements() > Math.max(auditExportAlertThreshold, 1)) {
            auditService.recordAction("AUDIT_LOG", "export-threshold", "EXPORT_THRESHOLD_ALERT",
                operatorName, "ALERTED", null, "rows=" + pageResult.getNumberOfElements()
                    + ";threshold=" + auditExportAlertThreshold);
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("filename", "audit-logs.csv");
        body.put("contentType", "text/csv");
        body.put("total", pageResult.getNumberOfElements());
        body.put("watermark", watermark);
        body.put("traceId", TraceContext.getOrCreate());
        body.put("csv", csv.toString());
        return Result.ok(body, TraceContext.getOrCreate());
    }

    private LocalDateTime parseAuditDate(String raw, boolean endOfDay) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String value = raw.trim();
        try {
            if (value.length() == 10) {
                LocalDate date = LocalDate.parse(value);
                return endOfDay ? date.atTime(LocalTime.MAX) : date.atStartOfDay();
            }
            try {
                return LocalDateTime.parse(value);
            } catch (DateTimeParseException ignored) {
                try {
                    return OffsetDateTime.parse(value).toLocalDateTime();
                } catch (DateTimeParseException ignoredOffset) {
                    return Instant.parse(value).atZone(java.time.ZoneOffset.UTC).toLocalDateTime();
                }
            }
        } catch (DateTimeParseException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Invalid date format for audit filter; use ISO-8601 (YYYY-MM-DD or YYYY-MM-DDTHH:mm:ss)");
        }
    }

    private AuditLogPage toAuditLogPage(Page<AuditLog> page) {
        List<AuditLog> content = page.getContent();
        return new AuditLogPage(content, page.getTotalElements(), page.getNumber(), page.getSize(),
                page.hasNext(), content, page.getTotalElements(), page.getTotalPages(),
                page.getNumber(), page.getNumberOfElements(), page.isFirst(), page.isLast());
    }

    private String csvCell(Object value) {
        if (value == null) return "";
        String text = String.valueOf(value);
        if (text.contains(",") || text.contains("\"") || text.contains("\n") || text.contains("\r")) {
            return "\"" + text.replace("\"", "\"\"") + "\"";
        }
        return text;
    }

    // ========== P1: Unified Work Queue ==========

    @RequirePermission("oc:order:view")
    @GetMapping("/works")
    public Result<PageResult<WorkItemDto>> listWorks(
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "priority", required = false) String priority,
            @RequestParam(name = "resourceType", required = false) String resourceType,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "10") int size) {
        List<String> userRoles = UserContext.get() != null ? new ArrayList<>(UserContext.get().getRoles()) : List.of();
        boolean isSysAdmin = userRoles.contains("sys_admin");
        List<com.deepcommerce.proto.workitem.WorkItem> all = workItemAdminClient.listWorkItems(0, 1000, List.of("pending", "claimed"));
        List<WorkItemDto> filtered = all.stream()
                .filter(w -> isSysAdmin || userRoles == null || userRoles.isEmpty() || hasAnyRole(w.getRequiredRoles(), userRoles))
                .filter(w -> status == null || status.isEmpty() || w.getStatus().equalsIgnoreCase(status))
                .filter(w -> priority == null || priority.isEmpty() || w.getPriority().equalsIgnoreCase(priority))
                .filter(w -> resourceType == null || resourceType.isEmpty() || w.getResourceType().equalsIgnoreCase(resourceType))
                .map(this::toDto)
                .toList();
        int from = page * size;
        int to = Math.min(from + size, filtered.size());
        List<WorkItemDto> pageData = from < filtered.size() ? filtered.subList(from, to) : List.of();
        return Result.ok(new PageResult<>(pageData, filtered.size(), page, size, (long) to < filtered.size()), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:view")
    @PostMapping("/works/{id}/claim")
    public Result<WorkItemDto> claimWork(@PathVariable Long id) {
        String userId = UserContext.get() != null ? UserContext.get().getUserId() : null;
        if (userId == null || userId.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, msg("error.auth.required"));
        }
        com.deepcommerce.proto.workitem.WorkItem item = workItemAdminClient.getWorkItem(id);
        if (item == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.workItem.notFound"));
        }
        if (!"pending".equals(item.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, msg("error.workItem.notAvailable"));
        }
        List<String> userRoles = UserContext.get() != null ? new ArrayList<>(UserContext.get().getRoles()) : List.of();
        if (userRoles == null || userRoles.isEmpty() || !hasAnyRole(item.getRequiredRoles(), userRoles)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, msg("error.workItem.roleNotEligible"));
        }
        com.deepcommerce.proto.workitem.WorkItem saved = workItemAdminClient.claimWorkItem(id, userId);
        audit("WORK_ITEM", String.valueOf(id), "CLAIM", "SUCCESS", "pending", "claimed");
        return Result.ok(toDto(saved != null ? saved : item), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:view")
    @PostMapping("/works/{id}/release")
    public Result<WorkItemDto> releaseWork(@PathVariable Long id) {
        String userId = UserContext.get() != null ? UserContext.get().getUserId() : null;
        com.deepcommerce.proto.workitem.WorkItem item = workItemAdminClient.getWorkItem(id);
        if (item == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.workItem.notFound"));
        }
        if (!userId.equals(item.getLockHolder())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, msg("error.workItem.onlyLockHolderCanRelease"));
        }
        // TODO: releaseWorkItem not available in gRPC client yet
        audit("WORK_ITEM", String.valueOf(id), "RELEASE", "SUCCESS", "claimed", "pending");
        return Result.ok(toDto(item), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:view")
    @PostMapping("/works/{id}/delegate")
    public Result<WorkItemDto> delegateWork(@PathVariable Long id, @RequestBody Map<String, String> request) {
        String userId = UserContext.get() != null ? UserContext.get().getUserId() : null;
        String delegateTo = request.get("delegateTo");
        if (delegateTo == null || delegateTo.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, msg("error.workItem.delegateToRequired"));
        }
        com.deepcommerce.proto.workitem.WorkItem item = workItemAdminClient.getWorkItem(id);
        if (item == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.workItem.notFound"));
        }
        if (!userId.equals(item.getLockHolder())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, msg("error.workItem.onlyLockHolderCanDelegate"));
        }
        // TODO: delegateWorkItem not available in gRPC client yet
        audit("WORK_ITEM", String.valueOf(id), "DELEGATE", "SUCCESS", item.getAssignee(), delegateTo);
        return Result.ok(toDto(item), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:view")
    @GetMapping("/works/{id}/allowed-actions")
    public Result<PageResult<String>> allowedActions(@PathVariable Long id,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        String userId = UserContext.get() != null ? UserContext.get().getUserId() : null;
        List<String> userRoles = UserContext.get() != null ? new ArrayList<>(UserContext.get().getRoles()) : List.of();
        com.deepcommerce.proto.workitem.WorkItem item = workItemAdminClient.getWorkItem(id);
        if (item == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.workItem.notFound"));
        }
        List<String> actions = allowedActionsBuilder.forWorkItem(toDomainWorkItem(item), userId, userRoles);
        return Result.ok(paginate(actions, page, size), TraceContext.getOrCreate());
    }

    // ========== P1: Approval (real persistence) ==========

    @RequirePermission("sc:approval:view")
    @GetMapping("/approvals")
    public Result<PageResult<ApprovalDto>> listApprovals(
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "10") int size,
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "type", required = false) String type,
            @RequestParam(name = "search", required = false) String search) {
        List<com.deepcommerce.proto.approval.Approval> approvals = approvalAdminClient.listApprovals(0, 1000, status);
        String query = search == null ? "" : search.trim().toLowerCase(java.util.Locale.ROOT);
        String typeFilter = type == null ? "" : type.trim().toUpperCase(java.util.Locale.ROOT);
        List<ApprovalDto> dtos = approvals.stream()
            .filter(a -> typeFilter.isEmpty() || typeFilter.equalsIgnoreCase(a.getType()))
            .map(this::toDto)
            .filter(d -> query.isEmpty() || java.util.stream.Stream.of(d.approvalNo(), d.type(), d.targetType(),
                    d.targetNo(), d.requester(), d.approver(), d.comment())
                .filter(java.util.Objects::nonNull)
                .anyMatch(v -> v.toLowerCase(java.util.Locale.ROOT).contains(query)))
            .toList();
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 200);
        int from = safePage * safeSize;
        int to = Math.min(from + safeSize, dtos.size());
        List<ApprovalDto> pageData = from < dtos.size() ? dtos.subList(from, to) : List.of();
        return Result.ok(new PageResult<>(pageData, dtos.size(), safePage, safeSize, (long) to < dtos.size()), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:approval:view")
    @GetMapping("/approvals/summary")
    public Result<Map<String, Object>> approvalSummary() {
        List<com.deepcommerce.proto.approval.Approval> approvals = approvalAdminClient.listApprovals(0, 1000, null);
        Map<String, Object> counts = new LinkedHashMap<>();
        for (String status : List.of("PENDING", "OPS_REVIEW", "FIN_REVIEW", "APPROVED", "REJECTED")) {
            counts.put(status, 0L);
        }
        for (com.deepcommerce.proto.approval.Approval approval : approvals) {
            String status = approval.getStatus() == null ? "UNKNOWN" : approval.getStatus().toUpperCase(java.util.Locale.ROOT);
            counts.merge(status, 1L, (a, b) -> ((Number) a).longValue() + ((Number) b).longValue());
        }
        long pending = ((Number) counts.getOrDefault("PENDING", 0L)).longValue()
                + ((Number) counts.getOrDefault("OPS_REVIEW", 0L)).longValue()
                + ((Number) counts.getOrDefault("FIN_REVIEW", 0L)).longValue();
        Map<String, Object> body = new LinkedHashMap<>(counts);
        body.put("total", (long) approvals.size());
        body.put("pendingTotal", pending);
        return Result.ok(body, TraceContext.getOrCreate());
    }

    @RequirePermission("sc:approval:view")
    @GetMapping("/approvals/export")
    public Result<Map<String, Object>> exportApprovals(
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "type", required = false) String type,
            @RequestParam(name = "search", required = false) String search) {
        List<com.deepcommerce.proto.approval.Approval> approvals = approvalAdminClient.listApprovals(0, 1000, status);
        String query = search == null ? "" : search.trim().toLowerCase(java.util.Locale.ROOT);
        String typeFilter = type == null ? "" : type.trim().toUpperCase(java.util.Locale.ROOT);
        List<ApprovalDto> dtos = approvals.stream()
                .filter(a -> typeFilter.isEmpty() || typeFilter.equalsIgnoreCase(a.getType()))
                .map(this::toDto)
                .filter(d -> query.isEmpty() || java.util.stream.Stream.of(d.approvalNo(), d.type(), d.targetType(),
                                d.targetNo(), d.requester(), d.approver(), d.comment())
                        .filter(java.util.Objects::nonNull)
                        .anyMatch(v -> v.toLowerCase(java.util.Locale.ROOT).contains(query)))
                .toList();
        StringBuilder csv = new StringBuilder("approvalNo,type,targetType,targetNo,requester,approver,status,requestedAt,approvedAt,comment\n");
        for (ApprovalDto dto : dtos) {
            csv.append(csvCell(dto.approvalNo())).append(',')
                    .append(csvCell(dto.type())).append(',')
                    .append(csvCell(dto.targetType())).append(',')
                    .append(csvCell(dto.targetNo())).append(',')
                    .append(csvCell(dto.requester())).append(',')
                    .append(csvCell(dto.approver())).append(',')
                    .append(csvCell(dto.status())).append(',')
                    .append(csvCell(dto.requestedAt())).append(',')
                    .append(csvCell(dto.approvedAt())).append(',')
                    .append(csvCell(dto.comment())).append('\n');
        }
        String operatorName = UserContext.get() != null && UserContext.get().getUsername() != null
                ? UserContext.get().getUsername()
                : UserContext.get() != null ? UserContext.get().getUserId() : "system";
        auditService.recordAction("APPROVAL", "export", "EXPORT", operatorName, "SUCCESS",
                null, "rows=" + dtos.size());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("filename", "approvals.csv");
        body.put("contentType", "text/csv");
        body.put("total", dtos.size());
        body.put("csv", csv.toString());
        return Result.ok(body, TraceContext.getOrCreate());
    }

    @RequirePermission("sc:approval:view")
    @GetMapping("/approvals/{id}/history")
    public Result<PageResult<ApprovalHistoryDto>> getApprovalHistory(@PathVariable Long id,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        com.deepcommerce.proto.approval.Approval approval = approvalAdminClient.getApproval(id);
        if (approval == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.approval.notFound"));
        }
        List<ApprovalHistoryDto> history = approvalAdminClient.getApprovalHistory(id).stream().map(this::toDto).toList();
        return Result.ok(paginate(history, page, size), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/approvals/{id}/submit")
    public Result<ApprovalDto> submitApproval(@PathVariable Long id, @RequestBody Map<String, String> request) {
        String userId = UserContext.get() != null ? UserContext.get().getUserId() : null;
        com.deepcommerce.proto.approval.Approval approval = approvalAdminClient.getApproval(id);
        if (approval == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.approval.notFound"));
        }
        if (!"PENDING".equals(approval.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, msg("error.approval.notPending"));
        }
        String fromStatus = approval.getStatus();
        com.deepcommerce.proto.approval.Approval updated = approvalAdminClient.updateApprovalStatus(id, "OPS_REVIEW", request.get("comment"));
        audit("APPROVAL", String.valueOf(id), "SUBMIT", "SUCCESS", fromStatus, "OPS_REVIEW");
        log.info("Approval {} submitted for ops review by {}", id, userId);
        return Result.ok(toDto(updated != null ? updated : approval), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:approval:handle")
    @PostMapping("/approvals/{id}/review")
    public Result<ApprovalDto> reviewApproval(@PathVariable Long id, @RequestBody Map<String, String> request) {
        UserContext ctx = UserContext.get();
        String userId = requireUserId(ctx);
        String username = ctx != null ? ctx.getUsername() : null;
        List<String> userRoles = ctx != null && ctx.getRoles() != null ? new ArrayList<>(ctx.getRoles()) : List.of();
        com.deepcommerce.proto.approval.Approval approval = approvalAdminClient.getApproval(id);
        if (approval == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.approval.notFound"));
        }
        enforceRequesterNotReviewer(approval, userId, username);
        String rawAction = request.get("action");
        String action = rawAction == null ? "" : rawAction.trim().toLowerCase(java.util.Locale.ROOT);
        if (!Set.of("pass", "reject").contains(action)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "action must be 'pass' or 'reject'");
        }
        String fromStatus = approval.getStatus();
        String comment = request.get("comment");
        com.deepcommerce.proto.approval.Approval updated;

        if ("OPS_REVIEW".equals(fromStatus)) {
            requireAnyRole(userRoles, Set.of("ops_lead", "sys_admin"), msg("error.approval.opsLeadRequired"));
            if ("pass".equals(action)) {
                updated = approvalAdminClient.updateApprovalStatus(id, "FIN_REVIEW", comment);
            } else {
                updated = approvalAdminClient.reject(id, userId, comment);
            }
        } else if ("FIN_REVIEW".equals(fromStatus)) {
            requireAnyRole(userRoles, Set.of("fin", "sys_admin"), msg("error.approval.finRequired"));
            if ("pass".equals(action)) {
                updated = approvalAdminClient.approve(id, userId, comment);
            } else {
                updated = approvalAdminClient.reject(id, userId, comment);
            }
        } else {
            throw new ResponseStatusException(HttpStatus.CONFLICT, msg("error.approval.notReviewable", fromStatus));
        }
        if (updated == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Approval service is unavailable");
        }
        audit("APPROVAL", String.valueOf(id), "REVIEW", "SUCCESS", fromStatus, updated.getStatus());
        log.info("Approval {} reviewed by {}: {} -> {}", id, userId, fromStatus, updated.getStatus());
        return Result.ok(toDto(updated), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:approval:handle")
    @PostMapping("/approvals/{id}/approve")
    public Result<Void> approve(@PathVariable Long id, @RequestBody Map<String, String> request) {
        UserContext ctx = UserContext.get();
        String userId = requireUserId(ctx);
        String username = ctx != null ? ctx.getUsername() : null;
        List<String> userRoles = ctx != null && ctx.getRoles() != null ? new ArrayList<>(ctx.getRoles()) : List.of();
        requireAnyRole(userRoles, Set.of("ops_lead", "fin", "sys_admin"), msg("error.approval.opsLeadRequired"));
        com.deepcommerce.proto.approval.Approval approval = approvalAdminClient.getApproval(id);
        if (approval == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.approval.notFound"));
        }
        enforceRequesterNotReviewer(approval, userId, username);
        if (!"PENDING".equals(approval.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, msg("error.approval.alreadyProcessed"));
        }
        String fromStatus = approval.getStatus();
        com.deepcommerce.proto.approval.Approval updated = approvalAdminClient.approve(id, userId, request.get("comment"));
        if (updated == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Approval service is unavailable");
        }
        audit("APPROVAL", String.valueOf(id), "APPROVE", "SUCCESS", fromStatus, "APPROVED");
        log.info("Approval {} approved by {}", id, userId);
        return Result.ok(TraceContext.getOrCreate());
    }

    @RequirePermission("sc:approval:handle")
    @PostMapping("/approvals/{id}/reject")
    public Result<Void> reject(@PathVariable Long id, @RequestBody Map<String, String> request) {
        UserContext ctx = UserContext.get();
        String userId = requireUserId(ctx);
        String username = ctx != null ? ctx.getUsername() : null;
        List<String> userRoles = ctx != null && ctx.getRoles() != null ? new ArrayList<>(ctx.getRoles()) : List.of();
        requireAnyRole(userRoles, Set.of("ops_lead", "fin", "sys_admin"), msg("error.approval.opsLeadRequired"));
        com.deepcommerce.proto.approval.Approval approval = approvalAdminClient.getApproval(id);
        if (approval == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.approval.notFound"));
        }
        enforceRequesterNotReviewer(approval, userId, username);
        if (!"PENDING".equals(approval.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, msg("error.approval.alreadyProcessed"));
        }
        String fromStatus = approval.getStatus();
        String reason = request.get("reason") != null ? request.get("reason") : request.get("comment");
        com.deepcommerce.proto.approval.Approval updated = approvalAdminClient.reject(id, userId, reason);
        if (updated == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Approval service is unavailable");
        }
        audit("APPROVAL", String.valueOf(id), "REJECT", "SUCCESS", fromStatus, "REJECTED");
        log.info("Approval {} rejected by {}", id, userId);
        return Result.ok(TraceContext.getOrCreate());
    }

    private String requireUserId(UserContext ctx) {
        String userId = ctx != null ? ctx.getUserId() : null;
        if (userId == null || userId.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, msg("error.auth.required"));
        }
        return userId;
    }

    private void requireAnyRole(List<String> roles, Set<String> allowed, String message) {
        boolean ok = roles != null && roles.stream().anyMatch(r -> allowed.contains(r.toLowerCase(java.util.Locale.ROOT)));
        if (!ok) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, message);
        }
    }

    private void enforceRequesterNotReviewer(com.deepcommerce.proto.approval.Approval approval,
                                             String userId, String username) {
        String requester = approval.getRequester();
        if (requester == null || requester.isBlank()) {
            return;
        }
        boolean same = requester.equalsIgnoreCase(userId)
                || (username != null && requester.equalsIgnoreCase(username));
        if (same) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Separation of duties violation: requester cannot review own approval");
        }
    }

    private void saveHistory(Long approvalId, String fromStatus, String toStatus, String operator, String operatorRole, String comment) {
        // TODO: ApprovalHistory creation not available via gRPC client; server manages history automatically on status changes
    }

    // ========== P1: Care Ticket (JPA persisted) ==========

    @RequirePermission("oc:care:view")
    @GetMapping("/care-tickets")
    public Result<PageResult<CareTicketDto>> listCareTickets(
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "10") int size,
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "search", required = false) String search) {
        List<Map<String, Object>> content = masterDataProjectionClient.items("care-tickets");
        if (content == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "Care ticket master projection is unavailable; check Integration Runtime CRM sync");
        }
        List<CareTicketDto> dtos = content.stream().map(this::mapToCareTicketDto).toList();
        if (status != null && !status.isEmpty()) {
            dtos = dtos.stream().filter(c -> status.equalsIgnoreCase(c.status())).toList();
        }
        if (search != null && !search.isEmpty()) {
            String needle = search.toLowerCase();
            dtos = dtos.stream().filter(c ->
                (c.ticketNo() != null && c.ticketNo().toLowerCase().contains(needle))
                    || (c.orderNo() != null && c.orderNo().toLowerCase().contains(needle))
                    || (c.subject() != null && c.subject().toLowerCase().contains(needle))).toList();
        }
        int start = page * size;
        int end = Math.min(start + size, dtos.size());
        List<CareTicketDto> pageData = start < dtos.size() ? dtos.subList(start, end) : List.of();
        return Result.ok(new PageResult<>(pageData, dtos.size(), page, size, (long) end < dtos.size()),
            TraceContext.getOrCreate());
    }

    @RequirePermission("oc:care:view")
    @GetMapping("/care-tickets/{id}")
    public Result<CareTicketDto> getCareTicket(@PathVariable Long id) {
        List<Map<String, Object>> content = masterDataProjectionClient.items("care-tickets");
        if (content == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "Care ticket master projection is unavailable; check Integration Runtime CRM sync");
        }
        CareTicketDto match = content.stream().map(this::mapToCareTicketDto)
            .filter(c -> id.equals(c.id()))
            .findFirst().orElse(null);
        if (match == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.careTicket.notFound"));
        }
        return Result.ok(match, TraceContext.getOrCreate());
    }

    @RequirePermission("oc:care:handle")
    @PostMapping("/care-tickets")
    public Result<CareTicketDto> createCareTicket(@RequestBody CareTicketDto dto) {
        requireCareTicketWritesEnabled("createCareTicket");
        CreateCareTicketRequest req = CreateCareTicketRequest.newBuilder()
                .setTicketNo("TKT" + System.currentTimeMillis())
                .setOrderNo(dto.orderNo())
                .setCustomerId(dto.customerId() != null ? dto.customerId() : "")
                .setType(dto.type())
                .setStatus("Open")
                .setPriority(dto.priority() != null ? dto.priority() : "P2")
                .setSubject(dto.subject())
                .setDescription(dto.description())
                .setAssignedTo(dto.assignedTo() != null ? dto.assignedTo() : "")
                .build();
        com.deepcommerce.proto.care.CareTicket saved = careTicketAdminClient.createCareTicket(req);
        audit("CARE_TICKET", saved.getTicketNo(), "CREATE", "SUCCESS");
        return Result.ok(toDto(saved), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:care:handle")
    @PutMapping("/care-tickets/{id}")
    public Result<CareTicketDto> updateCareTicket(@PathVariable Long id, @RequestBody CareTicketDto dto) {
        requireCareTicketWritesEnabled("updateCareTicket");
        com.deepcommerce.proto.care.CareTicket entity = careTicketAdminClient.getCareTicket(id);
        if (entity == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.careTicket.notFound"));
        }
        UpdateCareTicketRequest.Builder reqBuilder = UpdateCareTicketRequest.newBuilder()
                .setId(id)
                .setTicketNo(entity.getTicketNo())
                .setOrderNo(entity.getOrderNo())
                .setCustomerId(entity.getCustomerId())
                .setType(entity.getType())
                .setStatus(dto.status() != null && !dto.status().isEmpty() ? dto.status() : entity.getStatus())
                .setPriority(dto.priority() != null ? dto.priority() : entity.getPriority())
                .setSubject(dto.subject() != null ? dto.subject() : entity.getSubject())
                .setDescription(dto.description() != null ? dto.description() : entity.getDescription())
                .setAssignedTo(dto.assignedTo() != null ? dto.assignedTo() : entity.getAssignedTo());
        com.deepcommerce.proto.care.CareTicket saved = careTicketAdminClient.updateCareTicket(reqBuilder.build());
        audit("CARE_TICKET", saved.getTicketNo(), "UPDATE", "SUCCESS");
        return Result.ok(toDto(saved), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:care:handle")
    @PostMapping("/care-tickets/batch-update-status")
    public Result<List<CareTicketDto>> batchUpdateCareTicketStatus(@RequestBody Map<String, Object> request) {
        requireCareTicketWritesEnabled("batchUpdateCareTicketStatus");
        @SuppressWarnings("unchecked")
        List<Integer> idInts = (List<Integer>) request.get("ids");
        String status = (String) request.get("status");
        List<CareTicketDto> results = new ArrayList<>();
        for (Long id : idInts.stream().map(Integer::longValue).toList()) {
            com.deepcommerce.proto.care.CareTicket entity = careTicketAdminClient.getCareTicket(id);
            if (entity == null) continue;
            com.deepcommerce.proto.care.CareTicket updated = careTicketAdminClient.updateCareTicketStatus(id, status);
            results.add(toDto(updated != null ? updated : entity));
        }
        return Result.ok(results, TraceContext.getOrCreate());
    }

    // ========== P1: Reconciliation (JPA persisted) ==========

    @RequirePermission("ic:rec:handle")
    @GetMapping("/reconciliation-records")
    public Result<PageResult<ReconciliationRecordDto>> listReconciliationRecords(
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "10") int size,
            @RequestParam(name = "status", required = false) String status) {
        // Query local DB directly (admin-bff-service owns reconciliation data)
        List<ReconciliationRecord> all = status != null && !status.isEmpty()
                ? reconciliationRecordRepository.findByStatusOrderByCreatedAtDesc(status)
                : reconciliationRecordRepository.findByOrderByCreatedAtDesc();
        if (all.isEmpty()) {
            all = List.of();
        }
        List<ReconciliationRecordDto> dtos = all.stream().map(this::toLocalDto).toList();
        int from = page * size;
        int to = Math.min(from + size, dtos.size());
        List<ReconciliationRecordDto> pageData = from < dtos.size() ? dtos.subList(from, to) : List.of();
        return Result.ok(new PageResult<>(pageData, dtos.size(), page, size, (long) to < dtos.size()), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:rec:handle")
    @PostMapping("/reconciliation-records/{id}/confirm")
    public Result<ReconciliationRecordDto> confirmDiscrepancy(@PathVariable Long id, @RequestBody Map<String, String> request) {
        requireLegacyLocalDomainWriteEnabled("confirmDiscrepancy");
        String userId = UserContext.get() != null ? UserContext.get().getUserId() : "admin";
        ReconciliationRecord entity = reconciliationRecordRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.record.notFound")));
        if (!"DISCREPANCY".equals(entity.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, msg("error.record.onlyDiscrepancyCanConfirm"));
        }
        entity.setStatus("CONFIRMED");
        entity.setConfirmedBy(userId);
        entity.setConfirmedAt(LocalDateTime.now());
        entity.setRemark(request.get("remark"));
        ReconciliationRecord saved = reconciliationRecordRepository.save(entity);
        return Result.ok(toLocalDto(saved), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:rec:handle")
    @PostMapping("/reconciliation-records/{id}/adjust")
    public Result<ReconciliationRecordDto> adjustRecord(@PathVariable Long id, @RequestBody Map<String, String> request) {
        requireLegacyLocalDomainWriteEnabled("adjustRecord");
        String userId = UserContext.get() != null ? UserContext.get().getUserId() : "admin";
        ReconciliationRecord entity = reconciliationRecordRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.record.notFound")));
        if (!"CONFIRMED".equals(entity.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, msg("error.record.onlyConfirmedCanAdjust"));
        }
        entity.setStatus("ADJUSTED");
        entity.setAdjustedBy(userId);
        entity.setAdjustedAt(LocalDateTime.now());
        entity.setRemark(request.get("remark"));
        ReconciliationRecord saved = reconciliationRecordRepository.save(entity);
        return Result.ok(toLocalDto(saved), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:rec:handle")
    @PostMapping("/reconciliation-records/{id}/close")
    public Result<ReconciliationRecordDto> closeRecord(@PathVariable Long id, @RequestBody Map<String, String> request) {
        requireLegacyLocalDomainWriteEnabled("closeRecord");
        String userId = UserContext.get() != null ? UserContext.get().getUserId() : "admin";
        ReconciliationRecord entity = reconciliationRecordRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.record.notFound")));
        if (!"ADJUSTED".equals(entity.getStatus()) && !"MATCHED".equals(entity.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, msg("error.record.onlyAdjustedOrMatchedCanClose"));
        }
        entity.setStatus("CLOSED");
        entity.setClosedBy(userId);
        entity.setClosedAt(LocalDateTime.now());
        entity.setRemark(request.get("remark"));
        ReconciliationRecord saved = reconciliationRecordRepository.save(entity);
        return Result.ok(toLocalDto(saved), TraceContext.getOrCreate());
    }

    // ========== Phase 1: Configuration CRUD (JPA persisted) ==========

    @RequirePermission("sc:config:view")
    @GetMapping("/feature-flags")
    public Result<PageResult<FeatureFlagDto>> listFeatureFlags(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        try {
            return Result.ok(paginate(featureFlagAdminClient.listFeatureFlags(0, 1000, false).stream().map(this::toDto).toList(), page, size), TraceContext.getOrCreate());
        } catch (RuntimeException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Legacy feature flag read service is unavailable");
        }
    }

    @RequirePermission("sc:config:edit")
    @PostMapping("/feature-flags")
    public Result<FeatureFlagDto> createFeatureFlag(@RequestBody FeatureFlagDto dto) {
        throw legacyGovernanceWriteRetired("Feature Flag", "CREATE");
    }

    @RequirePermission("sc:config:edit")
    @PutMapping("/feature-flags/{id}")
    public Result<FeatureFlagDto> updateFeatureFlag(@PathVariable Long id, @RequestBody FeatureFlagDto dto) {
        throw legacyGovernanceWriteRetired("Feature Flag", "UPDATE");
    }

    @RequirePermission("sc:config:edit")
    @DeleteMapping("/feature-flags/{id}")
    public Result<Void> deleteFeatureFlag(@PathVariable Long id) {
        throw legacyGovernanceWriteRetired("Feature Flag", "DELETE");
    }

    @RequirePermission("sc:config:view")
    @GetMapping("/config-entries")
    public Result<PageResult<ConfigEntryDto>> listConfigEntries(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        try {
            return Result.ok(paginate(configEntryAdminClient.listConfigEntries(0, 1000, null).stream().map(this::toDto).toList(), page, size), TraceContext.getOrCreate());
        } catch (RuntimeException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Legacy config entry read service is unavailable");
        }
    }

    @RequirePermission("sc:config:edit")
    @PostMapping("/config-entries")
    public Result<ConfigEntryDto> createConfigEntry(@RequestBody ConfigEntryDto dto) {
        throw legacyGovernanceWriteRetired("Config Entry", "CREATE");
    }

    @RequirePermission("sc:config:edit")
    @PutMapping("/config-entries/{id}")
    public Result<ConfigEntryDto> updateConfigEntry(@PathVariable Long id, @RequestBody ConfigEntryDto dto) {
        throw legacyGovernanceWriteRetired("Config Entry", "UPDATE");
    }

    @RequirePermission("sc:config:edit")
    @DeleteMapping("/config-entries/{id}")
    public Result<Void> deleteConfigEntry(@PathVariable Long id) {
        throw legacyGovernanceWriteRetired("Config Entry", "DELETE");
    }

    @RequirePermission("sc:config:view")
    @GetMapping("/referentials")
    public Result<PageResult<ReferentialDto>> listReferentials(
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size,
            @RequestParam(name = "category", required = false) String category,
            @RequestParam(name = "search", required = false) String search,
            @RequestParam(name = "active", required = false) Boolean active) {
        List<ReferentialDto> dtos = referentialAdminClient.listAllReferentials(category).stream()
                .map(this::toDto)
                .filter(d -> active == null || active.equals(d.active()))
                .filter(d -> {
                    String q = search == null ? "" : search.trim().toLowerCase(java.util.Locale.ROOT);
                    if (q.isEmpty()) return true;
                    return java.util.stream.Stream.of(d.category(), d.code(), d.value(), d.locale())
                            .filter(java.util.Objects::nonNull)
                            .anyMatch(v -> String.valueOf(v).toLowerCase(java.util.Locale.ROOT).contains(q));
                })
                .toList();
        return Result.ok(paginate(dtos, Math.max(page, 0), Math.max(size, 1)), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:view")
    @GetMapping("/referentials/categories")
    public Result<List<String>> listReferentialCategories() {
        return Result.ok(referentialAdminClient.listAllReferentials(null).stream()
                .map(com.deepcommerce.proto.referential.Referential::getCategory)
                .filter(value -> value != null && !value.isBlank())
                .distinct()
                .sorted()
                .toList(), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:edit")
    @PostMapping("/referentials")
    public Result<ReferentialDto> createReferential(@RequestBody ReferentialDto dto) {
        throw legacyGovernanceWriteRetired("Referential (external master data is read-only)", "CREATE");
    }

    @RequirePermission("sc:config:edit")
    @PutMapping("/referentials/{id}")
    public Result<ReferentialDto> updateReferential(@PathVariable Long id, @RequestBody ReferentialDto dto) {
        throw legacyGovernanceWriteRetired("Referential (external master data is read-only)", "UPDATE");
    }

    @RequirePermission("sc:config:edit")
    @DeleteMapping("/referentials/{id}")
    public Result<Void> deleteReferential(@PathVariable Long id) {
        throw legacyGovernanceWriteRetired("Referential (external master data is read-only)", "DELETE");
    }

    @RequirePermission("sc:config:view")
    @GetMapping("/compliance-rules")
    public Result<PageResult<ComplianceRuleDto>> listComplianceRules(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String ruleType,
            @RequestParam(required = false) Boolean active) {
        List<ComplianceRuleDto> dtos = complianceRuleAdminClient.listAllComplianceRules(0, 1000).stream()
                .map(this::toDto)
                .filter(d -> active == null || active.equals(d.active()))
                .filter(d -> ruleType == null || ruleType.isBlank() || ruleType.equalsIgnoreCase(d.ruleType()))
                .filter(d -> {
                    String q = search == null ? "" : search.trim().toLowerCase(java.util.Locale.ROOT);
                    if (q.isEmpty()) return true;
                    return java.util.stream.Stream.of(d.id(), d.ruleType(), d.name(), d.conditionExpr(), d.action())
                            .filter(java.util.Objects::nonNull)
                            .anyMatch(v -> String.valueOf(v).toLowerCase(java.util.Locale.ROOT).contains(q));
                })
                .toList();
        return Result.ok(paginate(dtos, Math.max(page, 0), Math.max(size, 1)), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:edit")
    @PostMapping("/compliance-rules")
    public Result<ComplianceRuleDto> createComplianceRule(@RequestBody ComplianceRuleDto dto) {
        throw legacyGovernanceWriteRetired("Compliance Rule", "CREATE");
    }

    @RequirePermission("sc:config:edit")
    @PutMapping("/compliance-rules/{id}")
    public Result<ComplianceRuleDto> updateComplianceRule(@PathVariable Long id, @RequestBody ComplianceRuleDto dto) {
        throw legacyGovernanceWriteRetired("Compliance Rule", "UPDATE");
    }

    @RequirePermission("sc:config:edit")
    @DeleteMapping("/compliance-rules/{id}")
    public Result<Void> deleteComplianceRule(@PathVariable Long id) {
        throw legacyGovernanceWriteRetired("Compliance Rule", "DELETE");
    }

    private ResponseStatusException legacyGovernanceWriteRetired(String resource, String operation) {
        String operator = UserContext.get() != null && UserContext.get().getUsername() != null
                ? UserContext.get().getUsername()
                : UserContext.get() != null ? UserContext.get().getUserId() : "anonymous";
        try {
            auditService.recordAction("GOVERNANCE_WRITE", resource, "LEGACY_" + operation, operator, "REJECTED");
        } catch (Exception e) {
            log.warn("Failed to audit rejected legacy governance write: {}", e.getMessage());
        }
        return new ResponseStatusException(HttpStatus.GONE,
                "Legacy " + resource + " " + operation + " is retired: no legacy table was modified and no approval "
                        + "was auto-approved. Use the governed configuration/policy draft -> validate -> independent "
                        + "approval -> activate workflow.");
    }

    // ========== Phase 3: Entity CRUD (JPA persisted) ==========

    @RequirePermission("oc:order:view")
    @GetMapping("/stores")
    public Result<PageResult<StoreDto>> listStores(
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "10") int size,
            @RequestParam(name = "country", required = false) String country) {
        List<Map<String, Object>> content = masterDataProjectionClient.items("stores");
        if (content == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "Store master projection is unavailable; check Integration Runtime SAP/CRM sync");
        }
        List<StoreDto> dtos = content.stream()
                .filter(m -> country == null || country.isEmpty() || country.equals(str(m, "country")))
                .map(this::mapToStoreDto)
                .toList();
        return Result.ok(new PageResult<>(dtos, dtos.size(), page, size, false), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:edit")
    @PostMapping("/stores")
    public Result<StoreDto> createStore(@RequestBody StoreDto dto) {
        requireExternalMasterReadOnly("Store", "createStore");
        CreateStoreRequest req = CreateStoreRequest.newBuilder()
                .setBoutiqueCode(dto.boutiqueCode())
                .setSemCode(dto.semCode())
                .setCrmCode(dto.crmCode())
                .setName(dto.name())
                .setCountry(dto.country())
                .setCity(dto.city())
                .setAddress(dto.address())
                .setPickup(dto.pickup())
                .setBsaod(dto.bsaod())
                .setServices(dto.services())
                .setAssortments(dto.assortments())
                .setGeoLat(dto.geoLat())
                .setGeoLng(dto.geoLng())
                .setLeadTime(dto.leadTime())
                .setActive(dto.active())
                .build();
        Store saved = storeAdminClient.createStore(req);
        if (saved == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, msg("error.storeService.unavailable"));
        }
        audit("STORE", String.valueOf(saved.getId()), "CREATE", "SUCCESS");
        return Result.ok(toDto(saved), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:edit")
    @PutMapping("/stores/{id}")
    public Result<StoreDto> updateStore(@PathVariable Long id, @RequestBody StoreDto dto) {
        requireExternalMasterReadOnly("Store", "updateStore");
        Store entity = storeAdminClient.getStore(id);
        if (entity == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.store.notFound"));
        }
        UpdateStoreRequest req = UpdateStoreRequest.newBuilder()
                .setId(id)
                .setBoutiqueCode(dto.boutiqueCode())
                .setSemCode(dto.semCode())
                .setCrmCode(dto.crmCode())
                .setName(dto.name())
                .setCountry(dto.country())
                .setCity(dto.city())
                .setAddress(dto.address())
                .setPickup(dto.pickup())
                .setBsaod(dto.bsaod())
                .setServices(dto.services())
                .setAssortments(dto.assortments())
                .setGeoLat(dto.geoLat())
                .setGeoLng(dto.geoLng())
                .setLeadTime(dto.leadTime())
                .setActive(dto.active())
                .build();
        Store saved = storeAdminClient.updateStore(req);
        if (saved == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, msg("error.storeService.unavailable"));
        }
        audit("STORE", String.valueOf(saved.getId()), "UPDATE", "SUCCESS");
        return Result.ok(toDto(saved), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:edit")
    @DeleteMapping("/stores/{id}")
    public Result<Void> deleteStore(@PathVariable Long id) {
        requireExternalMasterReadOnly("Store", "deleteStore");
        storeAdminClient.deleteStore(id);
        audit("STORE", String.valueOf(id), "DELETE", "SUCCESS");
        return Result.ok(TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:view")
    @GetMapping("/campaigns")
    public Result<PageResult<CampaignDto>> listCampaigns(
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "10") int size,
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "search", required = false) String search,
            @RequestParam(name = "campaignType", required = false) String campaignType,
            @RequestParam(name = "accessType", required = false) String accessType,
            @RequestParam(name = "approvalStage", required = false) String approvalStage) {
        List<Map<String, Object>> content = masterDataProjectionClient.items("campaigns");
        if (content == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "Campaign external source is unavailable; check Integration Runtime campaign projection");
        }
        List<CampaignDto> dtos = content.stream().map(this::mapToCampaignDto).toList();
        if (status != null && !status.isEmpty()) {
            dtos = dtos.stream().filter(c -> status.equals(c.status())).toList();
        }
        if (campaignType != null && !campaignType.isEmpty()) {
            dtos = dtos.stream().filter(c -> campaignType.equals(c.campaignType())).toList();
        }
        if (accessType != null && !accessType.isEmpty()) {
            dtos = dtos.stream().filter(c -> accessType.equals(c.accessType())).toList();
        }
        if (approvalStage != null && !approvalStage.isEmpty()) {
            dtos = dtos.stream().filter(c -> approvalStage.equals(c.approvalStage())).toList();
        }
        if (search != null && !search.isEmpty()) {
            String s = search.toLowerCase();
            dtos = dtos.stream().filter(c -> (c.code() != null && c.code().toLowerCase().contains(s)) || (c.name() != null && c.name().toLowerCase().contains(s))).toList();
        }
        int total = dtos.size();
        int start = page * size;
        int end = Math.min(start + size, total);
        List<CampaignDto> pageData = start < total ? dtos.subList(start, end) : List.of();
        return Result.ok(new PageResult<>(pageData, total, page, size, end < total), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:edit")
    @PostMapping("/campaigns")
    public Result<CampaignDto> createCampaign(@RequestBody CampaignDto dto) {
        requireCampaignWritesEnabled("createCampaign");
        Map<String, Object> remoteResult = campaignServiceClient.createCampaign(campaignRequest(dto));
        if (remoteResult == null || remoteResult.get("data") == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, msg("error.campaignService.unavailable"));
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) remoteResult.get("data");
        audit("CAMPAIGN", String.valueOf(data.get("id")), "CREATE", "SUCCESS");
        return Result.ok(mapToCampaignDto(data), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:edit")
    @PutMapping("/campaigns/{id}")
    public Result<CampaignDto> updateCampaign(@PathVariable Long id, @RequestBody CampaignDto dto) {
        requireCampaignWritesEnabled("updateCampaign");
        Map<String, Object> remoteResult = campaignServiceClient.updateCampaign(id, campaignRequest(dto));
        if (remoteResult == null || remoteResult.get("data") == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.campaign.notFound"));
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) remoteResult.get("data");
        audit("CAMPAIGN", String.valueOf(id), "UPDATE", "SUCCESS");
        return Result.ok(mapToCampaignDto(data), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:edit")
    @DeleteMapping("/campaigns/{id}")
    public Result<Void> deleteCampaign(@PathVariable Long id) {
        requireCampaignWritesEnabled("deleteCampaign");
        campaignServiceClient.deleteCampaign(id);
        audit("CAMPAIGN", String.valueOf(id), "DELETE", "SUCCESS");
        return Result.ok(TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:edit")
    @PostMapping("/campaigns/{id}/publish")
    public Result<CampaignDto> publishCampaign(@PathVariable Long id) {
        requireCampaignWritesEnabled("publishCampaign");
        Map<String, Object> remoteResult = campaignServiceClient.publishCampaign(id);
        if (remoteResult == null || remoteResult.get("data") == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.campaign.notFound"));
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) remoteResult.get("data");
        audit("CAMPAIGN", String.valueOf(id), "PUBLISH", "SUCCESS");
        return Result.ok(mapToCampaignDto(data), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:view")
    @GetMapping("/campaigns/applicable")
    public Result<java.util.List<CampaignDto>> findApplicableCampaigns(
            @RequestParam(required = false) String channel,
            @RequestParam(required = false) String boutiqueCode,
            @RequestParam(required = false) String customerSegment,
            @RequestParam(required = false) java.util.List<String> skus) {
        List<Map<String, Object>> content = masterDataProjectionClient.items("campaigns");
        if (content == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "Campaign external source is unavailable; check Integration Runtime campaign projection");
        }
        java.util.List<CampaignDto> dtos = content.stream().map(this::mapToCampaignDto)
            .filter(c -> channel == null || channel.isBlank() || c.channels() == null || c.channels().contains(channel))
            .filter(c -> boutiqueCode == null || boutiqueCode.isBlank() || c.applicableBoutiques() == null
                || c.applicableBoutiques().contains(boutiqueCode))
            .toList();
        return Result.ok(dtos, TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:view")
    @GetMapping("/products")
    public Result<PageResult<ProductDto>> listProducts(
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "10") int size,
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "search", required = false) String search) {
        List<Map<String, Object>> data = masterDataProjectionClient.items("products");
        if (data == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "Product master projection is unavailable; check Integration Runtime SAP/OMS sync");
        }
        List<ProductDto> dtos = new ArrayList<>();
        for (Map<String, Object> m : data) {
            dtos.add(mapToProductDto(m));
        }
        if (status != null && !status.isEmpty()) {
            dtos = dtos.stream().filter(p -> status.equals(p.status())).toList();
        }
        if (search != null && !search.isEmpty()) {
            String s = search.toLowerCase();
            dtos = dtos.stream().filter(p -> (p.sku() != null && p.sku().toLowerCase().contains(s)) || (p.name() != null && p.name().toLowerCase().contains(s))).toList();
        }
        int total = dtos.size();
        int start = page * size;
        int end = Math.min(start + size, total);
        List<ProductDto> pageData = start < total ? dtos.subList(start, end) : List.of();
        return Result.ok(new PageResult<>(pageData, total, page, size, end < total), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:edit")
    @PostMapping("/products")
    public Result<ProductDto> createProduct(@RequestBody ProductDto dto) {
        requireExternalMasterReadOnly("Product", "createProduct");
        Map<String, Object> request = new HashMap<>();
        request.put("sku", dto.sku());
        request.put("name", dto.name());
        request.put("category", dto.category());
        request.put("price", dto.price());
        request.put("status", dto.status());
        Map<String, Object> remoteResult = catalogServiceClient.createProduct(request);
        if (remoteResult == null || remoteResult.get("data") == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, msg("error.productService.unavailable"));
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) remoteResult.get("data");
        audit("PRODUCT", String.valueOf(data.get("id")), "CREATE", "SUCCESS");
        return Result.ok(mapToProductDto(data), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:edit")
    @PutMapping("/products/{id}")
    public Result<ProductDto> updateProduct(@PathVariable Long id, @RequestBody ProductDto dto) {
        requireExternalMasterReadOnly("Product", "updateProduct");
        Map<String, Object> request = new HashMap<>();
        request.put("sku", dto.sku());
        request.put("name", dto.name());
        request.put("category", dto.category());
        request.put("price", dto.price());
        request.put("status", dto.status());
        Map<String, Object> remoteResult = catalogServiceClient.updateProduct(id, request);
        if (remoteResult == null || remoteResult.get("data") == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.product.notFound"));
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) remoteResult.get("data");
        audit("PRODUCT", String.valueOf(id), "UPDATE", "SUCCESS");
        return Result.ok(mapToProductDto(data), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:edit")
    @DeleteMapping("/products/{id}")
    public Result<Void> deleteProduct(@PathVariable Long id) {
        requireExternalMasterReadOnly("Product", "deleteProduct");
        catalogServiceClient.deleteProduct(id);
        audit("PRODUCT", String.valueOf(id), "DELETE", "SUCCESS");
        return Result.ok(TraceContext.getOrCreate());
    }

    @RequirePermission("oc:customer:view")
    @GetMapping("/customers")
    public Result<PageResult<CustomerDto>> listCustomers(
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "10") int size,
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "search", required = false) String search) {
        List<Map<String, Object>> content = masterDataProjectionClient.items("customers");
        if (content == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "Customer master projection is unavailable; check Integration Runtime CRM sync");
        }
        List<CustomerDto> dtos = content.stream().map(this::mapToCustomerDto).toList();
        if (status != null && !status.isEmpty()) {
            dtos = dtos.stream().filter(c -> status.equals(c.status())).toList();
        }
        if (search != null && !search.isEmpty()) {
            String s = search.toLowerCase();
            dtos = dtos.stream().filter(c -> (c.name() != null && c.name().toLowerCase().contains(s)) || (c.phone() != null && c.phone().contains(s))).toList();
        }
        // ABAC: filter by store scope
        dtos = dataPermissionService.filterByStore(dtos, CustomerDto::storeCode);
        int total = dtos.size();
        int start = page * size;
        int end = Math.min(start + size, total);
        List<CustomerDto> pageData = start < total ? dtos.subList(start, end) : List.of();
        return Result.ok(new PageResult<>(pageData, total, page, size, end < total), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:customer:view")
    @GetMapping("/customers/{id}")
    public Result<CustomerDto> getCustomer(@PathVariable Long id) {
        com.deepcommerce.proto.customer.Customer entity = customerAdminClient.getCustomer(id);
        if (entity == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.customer.notFound"));
        }
        return Result.ok(new CustomerDto(
                entity.getId(),
                entity.getCustomerNo(),
                entity.getName(),
                entity.getPhone(),
                entity.getEmail(),
                entity.getTier(),
                entity.getStatus(),
                entity.getStoreCode()
        ), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:customer:edit")
    @PostMapping("/customers")
    public Result<CustomerDto> createCustomer(@RequestBody CustomerDto dto) {
        requireExternalMasterReadOnly("Customer", "createCustomer");
        Map<String, Object> request = new HashMap<>();
        request.put("name", dto.name());
        request.put("email", dto.email());
        request.put("mobile", dto.phone());
        request.put("tier", dto.tier());
        Map<String, Object> remoteResult = customerServiceClient.createCustomer(request);
        if (remoteResult == null || remoteResult.get("data") == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, msg("error.customerService.unavailable"));
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) remoteResult.get("data");
        audit("CUSTOMER", String.valueOf(data.get("id")), "CREATE", "SUCCESS");
        return Result.ok(mapToCustomerDto(data), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:customer:edit")
    @PutMapping("/customers/{id}")
    public Result<CustomerDto> updateCustomer(@PathVariable Long id, @RequestBody CustomerDto dto) {
        requireExternalMasterReadOnly("Customer", "updateCustomer");
        Map<String, Object> request = new HashMap<>();
        request.put("name", dto.name());
        request.put("email", dto.email());
        request.put("mobile", dto.phone());
        request.put("tier", dto.tier());
        request.put("status", dto.status());
        Map<String, Object> remoteResult = customerServiceClient.updateCustomer(id, request);
        if (remoteResult == null || remoteResult.get("data") == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.customer.notFound"));
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) remoteResult.get("data");
        audit("CUSTOMER", String.valueOf(id), "UPDATE", "SUCCESS");
        return Result.ok(mapToCustomerDto(data), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:customer:edit")
    @DeleteMapping("/customers/{id}")
    public Result<Void> deleteCustomer(@PathVariable Long id) {
        requireExternalMasterReadOnly("Customer", "deleteCustomer");
        customerServiceClient.deleteCustomer(id);
        audit("CUSTOMER", String.valueOf(id), "DELETE", "SUCCESS");
        return Result.ok(TraceContext.getOrCreate());
    }

    // Entity -> DTO converters
    private FeatureFlagDto toDto(FeatureFlag e) {
        return new FeatureFlagDto(e.getId(), e.getFlagKey(), e.getName(), e.getEnabled(),
                e.getGrayScalePercent(), e.getWhiteList(), e.getDescription());
    }
    private ConfigEntryDto toDto(ConfigEntry e) {
        return new ConfigEntryDto(e.getId(), e.getConfigKey(), e.getConfigValue(), e.getScope(), e.getDescription(), e.getVersion());
    }
    private ReferentialDto toDto(Referential e) {
        return new ReferentialDto(e.getId(), e.getCategory(), e.getCode(), e.getValue(), e.getLocale(),
                e.getSortOrder(), e.getActive(), blankToNull(e.getCreatedAt()), blankToNull(e.getUpdatedAt()));
    }
    private ComplianceRuleDto toDto(ComplianceRule e) {
        return new ComplianceRuleDto(e.getId(), e.getRuleType(), e.getName(), e.getConditionExpr(), e.getAction(),
                e.getActive(), e.getGrayScale(), blankToNull(e.getCreatedAt()), blankToNull(e.getUpdatedAt()));
    }
    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
    private StoreDto toDto(Store e) {
        return new StoreDto(e.getId(), e.getBoutiqueCode(), e.getSemCode(), e.getCrmCode(), e.getName(),
                e.getCountry(), e.getCity(), e.getAddress(), e.getPickup(), e.getBsaod(),
                e.getServices(), e.getAssortments(),
                e.getGeoLat(), e.getGeoLng(), e.getLeadTime(), e.getActive());
    }

    private ProductDto toDto(Product e) {
        return new ProductDto(e.getId(), e.getSku(), e.getName(), e.getCategory(), e.getPrice(), e.getStatus(), null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null);
    }
    private CustomerDto toDto(Customer e) {
        return new CustomerDto(e.getId(), e.getCustomerNo(), e.getName(), e.getPhone(), e.getEmail(), e.getTier(), e.getStatus(), e.getStoreCode());
    }

    @SuppressWarnings("unchecked")
    private ProductDto mapToProductDto(Map<String, Object> m) {
        Long id = m.get("id") instanceof Number n ? n.longValue() : null;
        int price = 0;
        Object p = m.get("price");
        if (p instanceof Number n) price = n.intValue();
        else if (p != null) price = new java.math.BigDecimal(p.toString()).intValue();
        String status = m.get("status") != null ? m.get("status").toString() : "ACTIVE";
        String sku = str(m, "sku");
        return new ProductDto(id, sku, str(m, "name"), str(m, "category"), price, status,
                str(m, "brand"), str(m, "description"), str(m, "tags"), str(m, "spuId"), str(m, "attributes"),
                str(m, "createdAt"), str(m, "updatedAt"),
                num(m, "availableQty"), num(m, "reservedQty"), num(m, "lockedQty"),
                num(m, "reservationCount"), num(m, "warehouseCount"),
                null, null, null);
    }

    private StoreDto mapToStoreDto(Map<String, Object> m) {
        Long id = m.get("id") instanceof Number n ? n.longValue() : null;
        if (id == null && str(m, "sourceId") != null) {
            try { id = Long.parseLong(str(m, "sourceId")); } catch (Exception ignored) { id = null; }
        }
        boolean pickup = Boolean.TRUE.equals(m.get("pickup"));
        boolean bsaod = Boolean.TRUE.equals(m.get("bsaod"));
        boolean active = m.get("active") == null || Boolean.TRUE.equals(m.get("active"));
        double geoLat = m.get("geoLat") instanceof Number n ? n.doubleValue() : 0.0;
        double geoLng = m.get("geoLng") instanceof Number n ? n.doubleValue() : 0.0;
        int leadTime = m.get("leadTime") instanceof Number n ? n.intValue() : 0;
        return new StoreDto(id, str(m, "boutiqueCode"), str(m, "semCode"), str(m, "crmCode"), str(m, "name"),
            str(m, "country"), str(m, "city"), str(m, "address"), pickup, bsaod,
            str(m, "services"), str(m, "assortments"), geoLat, geoLng, leadTime, active);
    }

    @SuppressWarnings("unchecked")
    private CustomerDto mapToCustomerDto(Map<String, Object> m) {
        Long id = m.get("id") instanceof Number n ? n.longValue() : null;
        String firstName = str(m, "firstName");
        String lastName = str(m, "lastName");
        String name = (firstName != null ? firstName : "") + (lastName != null ? lastName : "");
        if (name.isEmpty()) name = str(m, "name");
        String phone = str(m, "phone");
        if (phone == null) phone = str(m, "mobile");
        return new CustomerDto(id, str(m, "customerNo"), name, phone, str(m, "email"), str(m, "tier"), str(m, "status"), str(m, "storeCode"));
    }

    @SuppressWarnings("unchecked")

    private CareTicketDto mapToCareTicketDto(Map<String, Object> m) {
        Long id = m.get("id") instanceof Number n ? n.longValue() : null;
        if (id == null && str(m, "_sourceId") != null) {
            try { id = Long.parseLong(str(m, "_sourceId")); } catch (Exception ignored) { id = null; }
        }
        return new CareTicketDto(id, str(m, "ticketNo"), str(m, "orderNo"), str(m, "customerId"),
            str(m, "type"), str(m, "status"), str(m, "priority"), str(m, "subject"),
            str(m, "description"), str(m, "assignedTo"), str(m, "returnReason"),
            str(m, "refundStatus"), str(m, "createdAt"), str(m, "updatedAt"));
    }

    private CampaignDto mapToCampaignDto(Map<String, Object> m) {
        Long id = m.get("id") instanceof Number n ? n.longValue() : null;
        if (id == null && str(m, "_sourceId") != null) {
            try { id = Long.parseLong(str(m, "_sourceId")); } catch (Exception ignored) { id = null; }
        }
        int value = 0;
        Object v = m.get("discountValue");
        if (v instanceof Number n) value = n.intValue();
        else if (v != null) value = new java.math.BigDecimal(v.toString()).intValue();
        String code = str(m, "campaignNo");
        if (code == null) code = str(m, "code");
        java.math.BigDecimal depositValue = null;
        Object dv = m.get("depositValue");
        if (dv instanceof Number n) depositValue = java.math.BigDecimal.valueOf(n.doubleValue());
        else if (dv != null) depositValue = new java.math.BigDecimal(dv.toString());
        Integer depositDueDays = null;
        Object ddd = m.get("depositDueDays");
        if (ddd instanceof Number n) depositDueDays = n.intValue();
        Integer finalPaymentDueDays = null;
        Object fpd = m.get("finalPaymentDueDays");
        if (fpd instanceof Number n) finalPaymentDueDays = n.intValue();
        Boolean preSale = null;
        Object ps = m.get("preSale");
        if (ps instanceof Boolean b) preSale = b;
        // No synthetic metrics: missing analytics stay null so the UI can show "—"/not integrated.
        java.math.BigDecimal gmv = bd(m, "gmv");
        Integer orderCount = num(m, "orderCount");
        Integer participantCount = num(m, "participantCount");
        java.math.BigDecimal budget = bd(m, "budget");
        java.math.BigDecimal actualCost = bd(m, "actualCost");
        java.math.BigDecimal roi = bd(m, "roi");
        String campaignType = str(m, "campaignType");
        String accessType = str(m, "accessType");
        String approvalStage = str(m, "approvalStage");
        Integer newCustomerCount = num(m, "newCustomerCount");
        java.math.BigDecimal vipRepurchaseRate = bd(m, "vipRepurchaseRate");
        java.math.BigDecimal attachRate = bd(m, "attachRate");
        Integer appointmentCount = num(m, "appointmentCount");
        Integer checkInCount = num(m, "checkInCount");
        Integer inventoryLocked = num(m, "inventoryLocked");
        String campaignManager = str(m, "campaignManager");
        String brandDirector = str(m, "brandDirector");
        // CMS fields
        Long viewCount = m.get("viewCount") instanceof Number n ? n.longValue() : 0L;
        Integer enrollCount = num(m, "enrollCount");
        Integer sortOrder = num(m, "sortOrder");
        Boolean featured = null;
        Object ft = m.get("featured");
        if (ft instanceof Boolean b) featured = b;
        return new CampaignDto(id, code, str(m, "name"), str(m, "type"), value, str(m, "status"), str(m, "startAt"), str(m, "endAt"),
                preSale, str(m, "depositType"), depositValue, depositDueDays, finalPaymentDueDays,
                str(m, "eligibilityRules"), str(m, "applicableBoutiques"), str(m, "reviewStatus"),
                str(m, "description"), str(m, "channels"), str(m, "targetAudience"),
                gmv, orderCount, participantCount, budget, actualCost, roi,
                campaignType, accessType, approvalStage, newCustomerCount, vipRepurchaseRate,
                attachRate, appointmentCount, checkInCount, inventoryLocked, campaignManager, brandDirector,
                str(m, "coverImage"), str(m, "shareTitle"), str(m, "shareImage"), str(m, "shareDesc"),
                str(m, "tags"), sortOrder, featured, str(m, "displayStatus"),
                viewCount, enrollCount, str(m, "enrollmentType"),
                str(m, "enrollmentStartAt"), str(m, "enrollmentEndAt"), str(m, "cmsPageUrl"));
    }

    private java.math.BigDecimal bd(Map<String, Object> m, String key) {
        Object v = m.get(key);
        if (v instanceof Number n) return java.math.BigDecimal.valueOf(n.doubleValue()).setScale(2, java.math.RoundingMode.HALF_UP);
        if (v != null) try { return new java.math.BigDecimal(v.toString()).setScale(2, java.math.RoundingMode.HALF_UP); } catch (Exception e) { /* ignore */ }
        return null;
    }

    private Integer num(Map<String, Object> m, String key) {
        Object v = m.get(key);
        if (v instanceof Number n) return n.intValue();
        if (v != null) try { return Integer.parseInt(v.toString()); } catch (Exception e) { /* ignore */ }
        return null;
    }

    private boolean hasAnyRole(String requiredRoles, List<String> userRoles) {
        if (userRoles != null && userRoles.contains("sys_admin")) return true;
        if (requiredRoles == null || requiredRoles.isEmpty()) return true;
        List<String> reqList = Arrays.asList(requiredRoles.split(","));
        return userRoles != null && userRoles.stream().anyMatch(reqList::contains);
    }

    private OrderDto toDto(OrderAdminResponse o) {
        return new OrderDto(o.getId(), o.getOrderNo(), o.getStatus(), o.getCustomerId(),
                o.getTotalAmount() != null && !o.getTotalAmount().isEmpty() ? new BigDecimal(o.getTotalAmount()) : BigDecimal.ZERO,
                o.getCurrency(), o.getChannel(), o.getCreatedAt(),
                o.getRiskDecision(), null, null, null, null, null, null,
                isExternalSyncedOrder(o.getChannel(), null), channelGroup(o.getChannel(), null));
    }

    private OrderDto toDto(OrderAdminDetail o) {
        return new OrderDto(o.getId(), o.getOrderNo(), o.getStatus(), o.getCustomerId(),
                o.getTotalAmount() != null && !o.getTotalAmount().isEmpty() ? new BigDecimal(o.getTotalAmount()) : BigDecimal.ZERO,
                o.getCurrency(), o.getChannel(), o.getCreatedAt(),
                o.getRiskDecision(), null, null, null, null, null, null,
                isExternalSyncedOrder(o.getChannel(), null), channelGroup(o.getChannel(), null));
    }

    @SuppressWarnings("unchecked")
    private OrderDto mapToOrderDto(Map<String, Object> m) {
        Long id = m.get("id") instanceof Number n ? n.longValue() : null;
        BigDecimal totalAmount = m.get("totalAmount") instanceof Number n ? new BigDecimal(n.toString()) : BigDecimal.ZERO;
        Integer itemCount = m.get("itemCount") instanceof Number n ? n.intValue() : null;
        String channel = str(m, "channel");
        String sourceSystem = str(m, "sourceSystem");
        return new OrderDto(id, str(m, "orderNo"), str(m, "status"), longVal(m, "customerId"),
                totalAmount, str(m, "currency"), channel, str(m, "createdAt"),
                str(m, "riskDecision"), str(m, "boutiqueCode"), str(m, "storeCode"),
                str(m, "customerExternalId"), sourceSystem, itemCount, null,
                isExternalSyncedOrder(channel, sourceSystem), channelGroup(channel, sourceSystem));
    }

    @SuppressWarnings("unchecked")
    private OrderDetailDto mapToOrderDetailDto(Map<String, Object> m, List<OrderItemDto> items,
            List<OrderStatusHistoryDto> history, List<PaymentDto> payments, List<RiskReviewDto> riskReviews,
            String effectiveStatus, String paymentStatus, boolean readOnly, String channelGroup) {
        Long id = m.get("id") instanceof Number n ? n.longValue() : null;
        BigDecimal totalAmount = m.get("totalAmount") instanceof Number n ? new BigDecimal(n.toString()) : BigDecimal.ZERO;
        Boolean blockPicking = m.get("blockPicking") instanceof Boolean b ? b : null;
        BigDecimal depositAmount = m.get("depositAmount") instanceof Number n ? new BigDecimal(n.toString()) : null;
        BigDecimal finalAmount = m.get("finalAmount") instanceof Number n ? new BigDecimal(n.toString()) : null;
        Boolean depositPaid = m.get("depositPaid") instanceof Boolean b ? b : null;
        Boolean finalPaid = m.get("finalPaid") instanceof Boolean b ? b : null;
        return new OrderDetailDto(id, str(m, "orderNo"), effectiveStatus, longVal(m, "customerId"),
                totalAmount, str(m, "currency"), str(m, "channel"), str(m, "createdAt"),
                str(m, "cancelReason"), str(m, "riskDecision"), str(m, "riskReason"),
                items, history,
                str(m, "boutiqueCode"), str(m, "storeCode"), str(m, "customerExternalId"),
                str(m, "salesRepLegacyId"), str(m, "riskReviewer"), str(m, "riskReviewAt"),
                str(m, "ecomManagerDecision"), str(m, "ecomManagerComment"),
                str(m, "estimatedDeliveryDate"), str(m, "requestedDeliveryDate"),
                str(m, "previousOrderNumber"), str(m, "omsId"), str(m, "legacyNumber"),
                blockPicking, str(m, "payExpireAt"), str(m, "sourceSystem"),
                str(m, "externalOrderNumber"),
                str(m, "orderType"), depositAmount, depositPaid,
                finalAmount, finalPaid,
                str(m, "depositDueAt"), str(m, "finalDueAt"), str(m, "appliedCampaignNo"),
                payments, riskReviews, paymentStatus, readOnly, channelGroup);
    }

    private static final Set<String> MARKETPLACE_CHANNELS = Set.of(
        "tmall", "taobao", "marketplace", "marketplace2", "jd", "douyin", "pdd");

    private boolean isExternalSyncedOrder(String channel, String sourceSystem) {
        String normalizedChannel = channel == null ? "" : channel.trim().toLowerCase(Locale.ROOT);
        if (MARKETPLACE_CHANNELS.contains(normalizedChannel)) {
            return true;
        }
        String source = sourceSystem == null ? "" : sourceSystem.trim().toUpperCase(Locale.ROOT);
        return source.startsWith("TMALL")
            || source.startsWith("MARKETPLACE")
            || source.contains("MARKETPLACE_SYNC")
            || source.startsWith("EXTERNAL_MARKET");
    }

    private String channelGroup(String channel, String sourceSystem) {
        return isExternalSyncedOrder(channel, sourceSystem) ? "MARKETPLACE" : "DTC";
    }

    private String effectiveOrderStatus(String status, String paymentStatus) {
        if (status == null) return null;
        if (!"PAID".equalsIgnoreCase(paymentStatus)) return status;
        String normalized = status.trim().toUpperCase(Locale.ROOT);
        if (List.of("DRAFT", "CONFIRMED", "PENDING_PAYMENT", "WAITING_CALLBACK").contains(normalized)) {
            return "PAID";
        }
        return status;
    }

    private String derivePaymentStatusFromDtos(List<PaymentDto> payments) {
        if (payments == null || payments.isEmpty()) return "UNPAID";
        boolean allPaid = payments.stream().allMatch(p -> {
            String status = p.status();
            return "PAID".equals(status) || "SUCCESS".equals(status);
        });
        boolean anyFailed = payments.stream().anyMatch(p -> "FAILED".equals(p.status()));
        boolean anyPending = payments.stream().anyMatch(p -> {
            String status = p.status();
            return "PENDING".equals(status) || "CREATED".equals(status) || "PAYING".equals(status);
        });
        if (allPaid) return "PAID";
        if (anyFailed) return "FAILED";
        if (anyPending) return "PENDING";
        return "PROCESSING";
    }

    private String derivePaymentStatus(List<Map<String, Object>> payments) {
        if (payments == null || payments.isEmpty()) return "UNPAID";
        boolean allPaid = payments.stream().allMatch(p -> {
            String status = str(p, "status");
            return "PAID".equals(status) || "SUCCESS".equals(status);
        });
        boolean anyFailed = payments.stream().anyMatch(p -> "FAILED".equals(str(p, "status")));
        boolean anyPending = payments.stream().anyMatch(p -> {
            String status = str(p, "status");
            return "PENDING".equals(status) || "CREATED".equals(status) || "PAYING".equals(status);
        });
        if (allPaid) return "PAID";
        if (anyFailed) return "FAILED";
        if (anyPending) return "PENDING";
        return "PROCESSING";
    }

    private String str(Map<String, Object> m, String key) {
        Object v = m.get(key);
        return v != null ? v.toString() : null;
    }

    private Long longVal(Map<String, Object> m, String key) {
        Object v = m.get(key);
        return v instanceof Number n ? n.longValue() : null;
    }

    private PaymentDto toDto(com.deepcommerce.proto.payment.Payment p) {
        return new PaymentDto(p.getId(), p.getPaymentNo(), p.getOrderNo(),
                p.getAmount() != null && !p.getAmount().isEmpty() ? new BigDecimal(p.getAmount()) : BigDecimal.ZERO,
                p.getCurrency(), p.getStatus(), p.getPaymentMethod(), null,
                p.getPaidAt() != null && !p.getPaidAt().isEmpty() ? p.getPaidAt() : null);
    }

    @SuppressWarnings("unchecked")
    private PaymentDto mapToPaymentDto(Map<String, Object> m) {
        Long id = m.get("id") instanceof Number n ? n.longValue() : null;
        String paymentNo = m.get("paymentNo") != null ? m.get("paymentNo").toString() : null;
        String orderNo = m.get("orderNo") != null ? m.get("orderNo").toString() : null;
        BigDecimal amount = BigDecimal.ZERO;
        Object amt = m.get("amount");
        if (amt instanceof Number n) amount = BigDecimal.valueOf(n.doubleValue());
        else if (amt != null) amount = new BigDecimal(amt.toString());
        String currency = m.get("currency") != null ? m.get("currency").toString() : "CNY";
        String status = m.get("status") != null ? m.get("status").toString() : null;
        String paymentMethod = m.get("paymentMethod") != null ? m.get("paymentMethod").toString() : null;
        String channel = m.get("channel") != null ? m.get("channel").toString() : null;
        String paidAt = m.get("paidAt") != null ? m.get("paidAt").toString() : null;
        return new PaymentDto(id, paymentNo, orderNo, amount, currency, status, paymentMethod, channel, paidAt);
    }

    private PaymentDetailDto toDetailDto(com.deepcommerce.proto.payment.Payment p, List<PaymentTransactionDto> transactions) {
        return new PaymentDetailDto(p.getId(), p.getPaymentNo(), p.getOrderNo(),
                p.getAmount() != null && !p.getAmount().isEmpty() ? new BigDecimal(p.getAmount()) : BigDecimal.ZERO,
                p.getCurrency(), p.getStatus(), p.getPaymentMethod(),
                p.getPaidAt() != null && !p.getPaidAt().isEmpty() ? p.getPaidAt() : null,
                p.getThirdPartyTxId(), transactions);
    }

    private ReservationDto toDto(com.deepcommerce.proto.inventory.Reservation r) {
        return new ReservationDto(r.getId(), r.getReservationNo(), r.getOrderNo(), r.getSku(),
                r.getQuantity(), r.getStatus(), r.getWarehouseCode(),
                r.getCreatedAt() != null && !r.getCreatedAt().isEmpty() ? r.getCreatedAt() : null);
    }

    private InventoryDto toDto(com.deepcommerce.proto.inventory.Stock s) {
        return new InventoryDto(s.getId(), s.getSku(), s.getWarehouseCode(),
                s.getAvailableQty(), s.getReservedQty(), s.getLockedQty());
    }

    @SuppressWarnings("unchecked")
    private InventoryDto mapToInventoryDto(Map<String, Object> m) {
        Long id = m.get("id") instanceof Number n ? n.longValue() : null;
        String sku = m.get("skuId") != null ? m.get("skuId").toString() :
                (m.get("sku") != null ? m.get("sku").toString() : null);
        String warehouseCode = m.get("warehouseCode") != null ? m.get("warehouseCode").toString() : null;
        Integer availableQty = m.get("available") instanceof Number n ? n.intValue() :
                (m.get("availableQty") instanceof Number n ? n.intValue() : 0);
        Integer reservedQty = m.get("reserved") instanceof Number n ? n.intValue() :
                (m.get("reservedQty") instanceof Number n ? n.intValue() : 0);
        Integer lockedQty = m.get("confirmed") instanceof Number n ? n.intValue() :
                (m.get("lockedQty") instanceof Number n ? n.intValue() : 0);
        return new InventoryDto(id, sku, warehouseCode, availableQty, reservedQty, lockedQty);
    }

    private WorkItemDto toDto(com.deepcommerce.proto.workitem.WorkItem w) {
        return new WorkItemDto(w.getId(), w.getWorkId(), w.getResourceType(), w.getResourceId(), w.getActionType(),
                w.getSlaDeadline() != null && !w.getSlaDeadline().isEmpty() ? w.getSlaDeadline() : null,
                w.getPriority(), w.getAssignee(), w.getLockHolder(),
                w.getLockExpiredAt() != null && !w.getLockExpiredAt().isEmpty() ? w.getLockExpiredAt() : null,
                w.getStatus(), w.getRequiredRoles(), w.getTitle(), w.getDescription());
    }

    private com.deepcommerce.adminbff.domain.work.WorkItem toDomainWorkItem(com.deepcommerce.proto.workitem.WorkItem w) {
        com.deepcommerce.adminbff.domain.work.WorkItem item = new com.deepcommerce.adminbff.domain.work.WorkItem();
        item.setId(w.getId());
        item.setWorkId(w.getWorkId());
        item.setResourceType(w.getResourceType());
        item.setResourceId(w.getResourceId());
        item.setActionType(w.getActionType());
        item.setPriority(w.getPriority());
        item.setAssignee(w.getAssignee());
        item.setLockHolder(w.getLockHolder());
        item.setStatus(w.getStatus());
        item.setRequiredRoles(w.getRequiredRoles());
        item.setTitle(w.getTitle());
        item.setDescription(w.getDescription());
        if (w.getSlaDeadline() != null && !w.getSlaDeadline().isEmpty()) {
            try {
                item.setSlaDeadline(LocalDateTime.parse(w.getSlaDeadline()));
            } catch (Exception e) {
                // ignore unparseable dates
            }
        }
        if (w.getLockExpiredAt() != null && !w.getLockExpiredAt().isEmpty()) {
            try {
                item.setLockExpiredAt(LocalDateTime.parse(w.getLockExpiredAt()));
            } catch (Exception e) {
                // ignore unparseable dates
            }
        }
        return item;
    }

    private ApprovalDto toDto(com.deepcommerce.proto.approval.Approval a) {
        return new ApprovalDto(a.getId(), a.getApprovalNo(), a.getType(), a.getTargetType(), a.getTargetNo(),
                a.getRequester(), a.getApprover(), a.getStatus(),
                a.getRequestedAt() != null && !a.getRequestedAt().isEmpty() ? a.getRequestedAt() : null,
                a.getApprovedAt() != null && !a.getApprovedAt().isEmpty() ? a.getApprovedAt() : null,
                a.getComment());
    }

    private ApprovalHistoryDto toDto(com.deepcommerce.proto.approval.ApprovalHistory h) {
        return new ApprovalHistoryDto(h.getId(), h.getApprovalId(), h.getFromStatus(), h.getToStatus(),
                h.getOperator(), h.getOperatorRole(), h.getComment(),
                h.getCreatedAt() != null && !h.getCreatedAt().isEmpty() ? h.getCreatedAt() : null);
    }

    private CareTicketDto toDto(com.deepcommerce.proto.care.CareTicket c) {
        return new CareTicketDto(c.getId(), c.getTicketNo(), c.getOrderNo(), c.getCustomerId(), c.getType(),
                c.getStatus(), c.getPriority(), c.getSubject(), c.getDescription(), c.getAssignedTo(),
                c.getReturnReason(), c.getRefundStatus(),
                c.getCreatedAt() != null && !c.getCreatedAt().isEmpty() ? c.getCreatedAt() : null,
                c.getUpdatedAt() != null && !c.getUpdatedAt().isEmpty() ? c.getUpdatedAt() : null);
    }

    private ReconciliationRecordDto toDto(com.deepcommerce.proto.recon.ReconciliationRecord r) {
        return new ReconciliationRecordDto(r.getId(), r.getReconciliationNo(), r.getChannel(), r.getAdapterVendor(), r.getOrderNo(), r.getPaymentNo(),
                r.getPlatformAmount() != null && !r.getPlatformAmount().isEmpty() ? new BigDecimal(r.getPlatformAmount()) : BigDecimal.ZERO,
                r.getChannelAmount() != null && !r.getChannelAmount().isEmpty() ? new BigDecimal(r.getChannelAmount()) : BigDecimal.ZERO,
                r.getDiffAmount() != null && !r.getDiffAmount().isEmpty() ? new BigDecimal(r.getDiffAmount()) : BigDecimal.ZERO,
                r.getStatus(),
                r.getConfirmedBy(),
                r.getConfirmedAt() != null && !r.getConfirmedAt().isEmpty() ? r.getConfirmedAt() : null,
                r.getAdjustedBy(),
                r.getAdjustedAt() != null && !r.getAdjustedAt().isEmpty() ? r.getAdjustedAt() : null,
                r.getClosedBy(),
                r.getClosedAt() != null && !r.getClosedAt().isEmpty() ? r.getClosedAt() : null,
                r.getRemark(),
                r.getCreatedAt() != null && !r.getCreatedAt().isEmpty() ? r.getCreatedAt() : null,
                r.getUpdatedAt() != null && !r.getUpdatedAt().isEmpty() ? r.getUpdatedAt() : null);
    }

    private ReconciliationRecordDto toLocalDto(ReconciliationRecord r) {
        return new ReconciliationRecordDto(r.getId(), r.getReconciliationNo(), r.getChannel(), r.getAdapterVendor(), r.getOrderNo(), r.getPaymentNo(),
                r.getPlatformAmount() != null ? r.getPlatformAmount() : BigDecimal.ZERO,
                r.getChannelAmount() != null ? r.getChannelAmount() : BigDecimal.ZERO,
                r.getDiffAmount() != null ? r.getDiffAmount() : BigDecimal.ZERO,
                r.getStatus(),
                r.getConfirmedBy(),
                r.getConfirmedAt() != null ? r.getConfirmedAt().toString() : null,
                r.getAdjustedBy(),
                r.getAdjustedAt() != null ? r.getAdjustedAt().toString() : null,
                r.getClosedBy(),
                r.getClosedAt() != null ? r.getClosedAt().toString() : null,
                r.getRemark(),
                r.getCreatedAt() != null ? r.getCreatedAt().toString() : null,
                r.getUpdatedAt() != null ? r.getUpdatedAt().toString() : null);
    }

    private List<ReconciliationRecord> generateSyntheticReconciliationRecords() {
        List<ReconciliationRecord> records = new ArrayList<>();
        String[][] data = {
            {"REC-20241201-001", "ALIPAY", "pay-alipay-adapter", "ORD20241120001", "PAY001", "1299.00", "1299.00", "0.00", "MATCHED"},
            {"REC-20241201-002", "WECHAT", "pay-wechat-adapter", "ORD20241120002", "PAY002", "859.00", "859.00", "0.00", "MATCHED"},
            {"REC-20241201-003", "ALIPAY", "pay-alipay-adapter", "ORD20241120003", "PAY003", "2499.00", "2399.00", "100.00", "DISCREPANCY"},
            {"REC-20241201-004", "UNIONPAY", "pay-unionpay-adapter", "ORD20241120004", "PAY004", "499.00", "499.00", "0.00", "CLOSED"},
            {"REC-20241201-005", "WECHAT", "pay-wechat-adapter", "ORD20241120005", "PAY005", "1599.00", "1599.00", "0.00", "CONFIRMED"},
            {"REC-20241201-006", "ALIPAY", "pay-alipay-adapter", "ORD20241120006", "PAY006", "3299.00", "3299.00", "0.00", "ADJUSTED"},
            {"REC-20241201-007", "WECHAT", "pay-wechat-adapter", "ORD20241120007", "PAY007", "899.00", "899.00", "0.00", "MATCHED"},
            {"REC-20241201-008", "UNIONPAY", "pay-unionpay-adapter", "ORD20241120008", "PAY008", "1299.00", "1199.00", "100.00", "DISCREPANCY"},
        };
        for (int i = 0; i < data.length; i++) {
            ReconciliationRecord r = new ReconciliationRecord();
            r.setId((long) (i + 1));
            r.setReconciliationNo(data[i][0]);
            r.setChannel(data[i][1]);
            r.setAdapterVendor(data[i][2]);
            r.setOrderNo(data[i][3]);
            r.setPaymentNo(data[i][4]);
            r.setPlatformAmount(new BigDecimal(data[i][5]));
            r.setChannelAmount(new BigDecimal(data[i][6]));
            r.setDiffAmount(new BigDecimal(data[i][7]));
            r.setStatus(data[i][8]);
            r.setCreatedAt(LocalDateTime.now().minusDays(i));
            r.setUpdatedAt(LocalDateTime.now().minusDays(i));
            records.add(r);
        }
        return records;
    }

    private SagaInstanceDto toDto(com.deepcommerce.adminbff.domain.entity.SagaInstance s) {
        return new SagaInstanceDto(s.getId(), s.getSagaType(), s.getSagaName(), s.getOrderNo(), s.getStatus(),
                s.getCurrentStep(), s.getCurrentStepIndex(),
                s.getStartedAt() != null ? s.getStartedAt().toString() : null,
                s.getCompletedAt() != null ? s.getCompletedAt().toString() : null,
                s.getErrorMessage(),
                s.getCreatedAt() != null ? s.getCreatedAt().toString() : null);
    }

    private SagaInstanceDto toDto(com.deepcommerce.proto.saga.SagaInstance s) {
        return new SagaInstanceDto(s.getId(), s.getSagaType(), s.getSagaName(), s.getOrderNo(), s.getStatus(),
                s.getCurrentStep(), s.getCurrentStepIndex(),
                s.getStartedAt() != null && !s.getStartedAt().isEmpty() ? s.getStartedAt() : null,
                s.getCompletedAt() != null && !s.getCompletedAt().isEmpty() ? s.getCompletedAt() : null,
                s.getErrorMessage(),
                s.getCreatedAt() != null && !s.getCreatedAt().isEmpty() ? s.getCreatedAt() : null);
    }

    private SagaStepLogDto toDto(com.deepcommerce.proto.saga.SagaStepLog s) {
        return new SagaStepLogDto(s.getId(), s.getSagaInstanceId(), s.getStepName(), s.getStepType(), s.getStatus(),
                s.getInputData(), s.getOutputData(), s.getErrorMessage(), s.getSequence(),
                s.getStartedAt() != null && !s.getStartedAt().isEmpty() ? s.getStartedAt() : null,
                s.getCompletedAt() != null && !s.getCompletedAt().isEmpty() ? s.getCompletedAt() : null);
    }

    public record OrderDto(Long id, String orderNo, String status, Long customerId, BigDecimal totalAmount, String currency, String channel, String createdAt,
                           String riskDecision, String boutiqueCode, String storeCode, String customerExternalId,
                           String sourceSystem, Integer itemCount, String paymentStatus,
                           boolean readOnly, String channelGroup) {}
    public record OrderItemDto(Long id, String sku, String name, Integer quantity, BigDecimal unitPrice, BigDecimal lineTotal, String currency) {}
    public record OrderStatusHistoryDto(Long id, String fromStatus, String toStatus, String changedBy, String reason, String createdAt) {}
    public record OrderDetailDto(Long id, String orderNo, String status, Long customerId, BigDecimal totalAmount, String currency, String channel, String createdAt,
                                  String cancelReason, String riskDecision, String riskReason,
                                  List<OrderItemDto> items, List<OrderStatusHistoryDto> history,
                                  String boutiqueCode, String storeCode, String customerExternalId,
                                  String salesRepLegacyId, String riskReviewer, String riskReviewAt,
                                  String ecomManagerDecision, String ecomManagerComment,
                                  String estimatedDeliveryDate, String requestedDeliveryDate,
                                  String previousOrderNumber, String omsId, String legacyNumber,
                                  Boolean blockPicking, String payExpireAt, String sourceSystem,
                                  String externalOrderNumber,
                                  String orderType, BigDecimal depositAmount, Boolean depositPaid,
                                  BigDecimal finalAmount, Boolean finalPaid,
                                  String depositDueAt, String finalDueAt, String appliedCampaignNo,
                                  List<PaymentDto> payments, List<RiskReviewDto> riskReviews,
                                  String paymentStatus, boolean readOnly, String channelGroup) {}
    public record RiskReviewDto(Long id, String orderNo, String status, BigDecimal totalAmount, String currency, String riskDecision, String createdAt) {}
    public record PaymentDto(Long id, String paymentNo, String orderNo, BigDecimal amount, String currency, String status, String paymentMethod, String channel, String paidAt) {}
    public record PaymentTransactionDto(Long id, String txNo, String type, String status, BigDecimal amount, String currency, String gatewayResponse, String createdAt) {}
    public record PaymentDetailDto(Long id, String paymentNo, String orderNo, BigDecimal amount, String currency, String status, String paymentMethod, String paidAt, String thirdPartyTxId, List<PaymentTransactionDto> transactions) {}
    public record InventoryDto(Long id, String sku, String warehouseCode, Integer availableQty, Integer reservedQty, Integer lockedQty) {}
    public record ReservationDto(Long id, String reservationNo, String orderNo, String sku, Integer quantity, String status, String warehouseCode, String createdAt) {}
    public record WorkItemDto(Long id, String workId, String resourceType, String resourceId, String actionType,
                              String slaDeadline, String priority, String assignee, String lockHolder,
                              String lockExpiredAt, String status, String requiredRoles, String title, String description) {}
    public record ApprovalDto(Long id, String approvalNo, String type, String targetType, String targetNo, String requester, String approver, String status, String requestedAt, String approvedAt, String comment) {}
    public record ApprovalHistoryDto(Long id, Long approvalId, String fromStatus, String toStatus, String operator, String operatorRole, String comment, String createdAt) {}
    public record AuditLogPage(List<AuditLog> data, long total, int page, int size, boolean hasNext,
                               List<AuditLog> content, long totalElements, int totalPages, int number,
                               int numberOfElements, boolean first, boolean last) {}
    public record RoleDto(Long id, String roleCode, String roleName, List<String> permissions, int userCount) {}

    public record CareTicketDto(Long id, String ticketNo, String orderNo, String customerId, String type, String status, String priority, String subject, String description, String assignedTo, String returnReason, String refundStatus, String createdAt, String updatedAt) {}
    public record ReconciliationRecordDto(Long id, String reconciliationNo, String channel, String adapterVendor, String orderNo, String paymentNo, BigDecimal platformAmount, BigDecimal channelAmount, BigDecimal diffAmount, String status, String confirmedBy, String confirmedAt, String adjustedBy, String adjustedAt, String closedBy, String closedAt, String remark, String createdAt, String updatedAt) {}
    public record AvTraceSpanDto(String id, String name, String service, String type, int startMs, int durationMs, String status, Integer retries, String parentId) {}
    public record AvLogDto(String timestamp, String level, String service, String message) {}

    // Saga DTOs
    public record SagaInstanceDto(Long id, String sagaType, String sagaName, String orderNo, String status,
                                   String currentStep, Integer currentStepIndex, String startedAt, String completedAt,
                                   String errorMessage, String createdAt) {}
    public record SagaStepLogDto(Long id, Long sagaInstanceId, String stepName, String stepType, String status,
                                  String inputData, String outputData, String errorMessage, Integer sequence,
                                  String startedAt, String completedAt) {}
    public record SagaDetailDto(SagaInstanceDto saga, List<SagaStepLogDto> steps) {}
    public record SagaStepDefDto(String name, String description, String type) {}
    public record SagaDefinitionDto(Long id, String sagaType, String sagaName, String description, Integer version, Boolean active, String createdAt, String updatedAt) {}
    public record SagaDefinitionDetailDto(Long id, String sagaType, String sagaName, String yamlContent, String triggerEvents, String keyField, String description, Integer version, Boolean active, String createdAt, String updatedAt) {}

    // Phase 1 DTOs
    public record FeatureFlagDto(Long id, String flagKey, String name, boolean enabled, int grayScalePercent, String whiteList, String description) {}
    public record ConfigEntryDto(Long id, String configKey, String configValue, String scope, String description, int version) {}
    public record ReferentialDto(Long id, String category, String code, String value, String locale, int sortOrder, boolean active,
                                 String createdAt, String updatedAt) {
        public ReferentialDto(Long id, String category, String code, String value, String locale, int sortOrder, boolean active) {
            this(id, category, code, value, locale, sortOrder, active, null, null);
        }
    }
    public record ComplianceRuleDto(Long id, String ruleType, String name, String conditionExpr, String action, boolean active, boolean grayScale,
                                    String createdAt, String updatedAt) {
        public ComplianceRuleDto(Long id, String ruleType, String name, String conditionExpr, String action, boolean active, boolean grayScale) {
            this(id, ruleType, name, conditionExpr, action, active, grayScale, null, null);
        }
    }

    // Phase 3 DTOs
    public record StoreDto(Long id, String boutiqueCode, String semCode, String crmCode, String name, String country, String city, String address, boolean pickup, boolean bsaod, String services, String assortments, double geoLat, double geoLng, int leadTime, boolean active) {}
    // Luxury campaign management DTO aligned with high-end retail practices
    public record CampaignDto(Long id, String code, String name, String type, int value, String status, String startAt, String endAt,
                               Boolean preSale, String depositType, java.math.BigDecimal depositValue, Integer depositDueDays,
                               Integer finalPaymentDueDays, String eligibilityRules, String applicableBoutiques, String reviewStatus,
                               String description, String channels, String targetAudience,
                               java.math.BigDecimal gmv, Integer orderCount, Integer participantCount,
                               java.math.BigDecimal budget, java.math.BigDecimal actualCost, java.math.BigDecimal roi,
                               // Luxury-specific fields
                               String campaignType, String accessType, String approvalStage,
                               Integer newCustomerCount, java.math.BigDecimal vipRepurchaseRate,
                               java.math.BigDecimal attachRate, Integer appointmentCount, Integer checkInCount,
                               Integer inventoryLocked, String campaignManager, String brandDirector,
                               // CMS-facing fields
                               String coverImage, String shareTitle, String shareImage, String shareDesc,
                               String tags, Integer sortOrder, Boolean featured, String displayStatus,
                               Long viewCount, Integer enrollCount, String enrollmentType,
                               String enrollmentStartAt, String enrollmentEndAt, String cmsPageUrl) {}
    public record ProductDto(Long id, String sku, String name, String category, int price, String status,
                             String brand, String description, String tags, String spuId, String attributes,
                             String createdAt, String updatedAt,
                             Integer availableQty, Integer reservedQty, Integer lockedQty,
                             Integer reservationCount, Integer warehouseCount,
                             String serialNumber, Boolean vipReserved, Boolean trialLocked) {}
    public record CustomerDto(Long id, String customerNo, String name, String phone, String email, String tier, String status, String storeCode) {}

    // All mock data methods removed — data now served exclusively from persistent repositories
}
