package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.adminbff.application.AuditService;
import com.deepcommerce.adminbff.application.DataPermissionService;
import com.deepcommerce.adminbff.application.DetectionService;
import com.deepcommerce.adminbff.application.InfrastructureHealthService;
import com.deepcommerce.adminbff.application.RabbitMqMonitorService;
import com.deepcommerce.adminbff.application.SagaService;
import com.deepcommerce.adminbff.application.ServiceRegistryService;
import com.deepcommerce.adminbff.domain.approval.Approval;
import com.deepcommerce.adminbff.domain.approval.ApprovalHistory;
import com.deepcommerce.adminbff.domain.approval.ApprovalHistoryRepository;
import com.deepcommerce.adminbff.domain.approval.ApprovalRepository;
import com.deepcommerce.adminbff.domain.audit.AuditLog;
import com.deepcommerce.adminbff.domain.audit.AuditLogRepository;
import com.deepcommerce.adminbff.domain.care.CareTicket;
import com.deepcommerce.adminbff.domain.care.CareTicketRepository;
import com.deepcommerce.adminbff.domain.config.*;
import com.deepcommerce.adminbff.domain.recon.ReconciliationRecord;
import com.deepcommerce.adminbff.domain.recon.ReconciliationRecordRepository;
import com.deepcommerce.adminbff.domain.entity.*;
import com.deepcommerce.adminbff.domain.order.OrderStateMachine;
import com.deepcommerce.adminbff.domain.work.WorkItem;
import com.deepcommerce.adminbff.domain.work.WorkItemRepository;
import com.deepcommerce.adminbff.infrastructure.client.InventoryServiceClient;
import com.deepcommerce.adminbff.infrastructure.client.OrderServiceClient;
import com.deepcommerce.adminbff.infrastructure.client.PaymentServiceClient;
import com.deepcommerce.adminbff.infrastructure.client.SagaOrchestratorClient;
import com.deepcommerce.adminbff.infrastructure.metrics.BusinessMetrics;
import com.deepcommerce.adminbff.infrastructure.security.AllowedActionsBuilder;
import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import com.deepcommerce.common.web.dto.PageResult;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.trace.TraceContext;
import com.deepcommerce.platform.security.permission.RequirePermission;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Slf4j
@RestController
@RequestMapping("/admin/api/v1")
@RequiredArgsConstructor
public class AdminController {

    private final MessageSource messageSource;
    private final OrderServiceClient orderServiceClient;
    private final PaymentServiceClient paymentServiceClient;
    private final InventoryServiceClient inventoryServiceClient;
    private final AuditService auditService;
    private final DataPermissionService dataPermissionService;
    private final InfrastructureHealthService infrastructureHealthService;
    private final ServiceRegistryService serviceRegistryService;
    private final RabbitMqMonitorService rabbitMqMonitorService;
    private final AllowedActionsBuilder allowedActionsBuilder;

    private final FeatureFlagRepository featureFlagRepository;
    private final ConfigEntryRepository configEntryRepository;
    private final ReferentialRepository referentialRepository;
    private final ComplianceRuleRepository complianceRuleRepository;
    private final StoreRepository storeRepository;
    private final CampaignRepository campaignRepository;
    private final ProductRepository productRepository;
    private final CustomerRepository customerRepository;
    private final WorkItemRepository workItemRepository;
    private final ApprovalRepository approvalRepository;
    private final ApprovalHistoryRepository approvalHistoryRepository;
    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final OrderStatusHistoryRepository orderStatusHistoryRepository;
    private final PaymentRepository paymentRepository;
    private final PaymentTransactionRepository paymentTransactionRepository;
    private final StockRepository stockRepository;
    private final ReservationRepository reservationRepository;
    private final CareTicketRepository careTicketRepository;
    private final ReconciliationRecordRepository reconciliationRecordRepository;
    private final SagaInstanceRepository sagaInstanceRepository;
    private final SagaStepLogRepository sagaStepLogRepository;
    private final AuditLogRepository auditLogRepository;
    private final OrderStateMachine orderStateMachine;
    private final SagaService sagaService;
    private final DetectionService detectionService;
    private final BusinessMetrics businessMetrics;
    private final SagaOrchestratorClient sagaOrchestratorClient;

    @Value("${admin.bff.mock-fallback.enabled:false}")
    private boolean mockFallbackEnabled;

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

    @RequirePermission("dc:infra:view")
    @GetMapping("/health/infrastructure")
    public Result<Map<String, Object>> healthInfrastructure() {
        Map<String, Object> result = infrastructureHealthService.probeAll();
        // Auto-create work items for DOWN services
        for (Map.Entry<String, Object> entry : result.entrySet()) {
            if (entry.getValue() instanceof Map<?, ?> statusMap) {
                String status = (String) statusMap.get("status");
                if ("DOWN".equals(status)) {
                    String serviceName = entry.getKey();
                    String detail = (String) statusMap.get("detail");
                    boolean exists = workItemRepository.findByStatusInOrderByPriorityAscSlaDeadlineAsc(List.of("pending", "claimed"))
                            .stream().anyMatch(w -> serviceName.equals(w.getResourceId()) && "INFRA_ALERT".equals(w.getResourceType()));
                    if (!exists) {
                        WorkItem wi = new WorkItem();
                        wi.setWorkId("INFRA-" + serviceName + "-" + System.currentTimeMillis());
                        wi.setResourceType("INFRA_ALERT");
                        wi.setResourceId(serviceName);
                        wi.setActionType("CHECK");
                        wi.setSlaDeadline(LocalDateTime.now().plusHours(2));
                        wi.setPriority("high");
                        wi.setStatus("pending");
                        wi.setRequiredRoles("ops_lead,sys_admin");
                        wi.setTitle("Infrastructure Alert: " + serviceName + " is DOWN");
                        wi.setDescription(detail != null ? detail : "Service " + serviceName + " health check failed");
                        workItemRepository.save(wi);
                    }
                }
            }
        }
        return Result.ok(result, TraceContext.getOrCreate());
    }

    // ========== Service Registry (dependencies.yaml) ==========

    @RequirePermission("sc:config:view")
    @GetMapping("/services")
    public Result<PageResult<Map<String, Object>>> listServices(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        List<String> services = serviceRegistryService.listAllServices();
        List<Map<String, Object>> items = services.stream().map(s -> {
            Map<String, Object> m = new HashMap<>();
            m.put("name", s);
            m.put("health", infrastructureHealthService.probeServiceByName(s));
            return m;
        }).toList();
        return Result.ok(paginate(items, page, size), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:view")
    @GetMapping("/services/{name}")
    public Result<Map<String, Object>> getServiceDetail(@PathVariable String name) {
        Map<String, Object> detail = serviceRegistryService.getServiceDetail(name);
        detail.put("health", infrastructureHealthService.probeServiceByName(name));
        return Result.ok(detail, TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:view")
    @GetMapping("/services/dependencies")
    public Result<Map<String, Object>> getDependenciesYaml() {
        String yaml = serviceRegistryService.getRawYaml();
        Map<String, Object> result = new HashMap<>();
        result.put("yaml", yaml);
        result.put("path", serviceRegistryService.getRegistryPath());
        return Result.ok(result, TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:edit")
    @PostMapping("/services/dependencies")
    public Result<Map<String, Object>> saveDependenciesYaml(@RequestBody Map<String, String> request) {
        String yaml = request.getOrDefault("yaml", "");
        serviceRegistryService.saveRawYaml(yaml);
        return Result.ok(Map.of("status", "saved", "path", serviceRegistryService.getRegistryPath()), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:edit")
    @PostMapping("/services/dependencies/validate")
    public Result<Map<String, Object>> validateDependenciesYaml(@RequestBody Map<String, String> request) {
        String yaml = request.getOrDefault("yaml", "");
        try {
            serviceRegistryService.validateYaml(yaml);
            return Result.ok(Map.of("valid", true, "message", "YAML is valid"), TraceContext.getOrCreate());
        } catch (IllegalArgumentException e) {
            return Result.ok(Map.of("valid", false, "message", e.getMessage()), TraceContext.getOrCreate());
        }
    }

    @RequirePermission("sc:config:view")
    @GetMapping("/services/dependencies/list")
    public Result<PageResult<Map<String, Object>>> listDependencies(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        List<Map<String, Object>> deps = serviceRegistryService.listDependencies();
        return Result.ok(paginate(deps, page, size), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:queue:view")
    @GetMapping("/mq/queues")
    public Result<PageResult<RabbitMqMonitorService.QueueInfo>> listQueues(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        return Result.ok(paginate(rabbitMqMonitorService.probeQueues(), page, size), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:view")
    @GetMapping("/dashboard/kpi")
    public Result<Map<String, Object>> getDashboardKpi() {
        List<String> userRoles = UserContext.get() != null ? new ArrayList<>(UserContext.get().getRoles()) : List.of();
        boolean isSysAdmin = userRoles.contains("sys_admin");
        boolean isOps = userRoles.contains("ops_lead") || userRoles.contains("store_manager");
        boolean isFin = userRoles.contains("fin");
        boolean isFraud = userRoles.contains("fraud_analyst");
        boolean isSa = userRoles.contains("sa");

        Map<String, Object> kpi = new HashMap<>();
        kpi.put("totalOrders", orderRepository.count());
        kpi.put("pendingPaymentOrders", orderRepository.findByStatusOrderByCreatedAtDesc("PENDING_PAYMENT").size());
        kpi.put("totalCareTickets", careTicketRepository.count());
        kpi.put("openCareTickets", careTicketRepository.findByStatusOrderByCreatedAtDesc("Open").size());

        if (isSysAdmin || isOps || isSa) {
            kpi.put("pendingApprovals", approvalRepository.findByStatusOrderByRequestedAtDesc("PENDING").size());
            kpi.put("opsReviewApprovals", approvalRepository.findByStatusOrderByRequestedAtDesc("OPS_REVIEW").size());
        }
        if (isSysAdmin || isFin) {
            kpi.put("discrepancyRecords", reconciliationRecordRepository.findByStatusOrderByCreatedAtDesc("DISCREPANCY").size());
            kpi.put("finReviewApprovals", approvalRepository.findByStatusOrderByRequestedAtDesc("FIN_REVIEW").size());
        }
        if (isFraud) {
            long riskReviewCount = orderRepository.findByStatusOrderByCreatedAtDesc("RISK_REVIEW").size();
            long rejectedCount = orderRepository.findByRiskDecisionOrderByCreatedAtDesc("REVIEW_REJECTED").size();
            kpi.put("highRiskOrders", (int) (riskReviewCount + rejectedCount));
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

        List<OrderEntity> all = status != null && !status.isEmpty()
                ? orderRepository.findByStatusOrderByCreatedAtDesc(status)
                : orderRepository.findAll();
        if (search != null && !search.isEmpty()) {
            String s = search.toLowerCase();
            all = all.stream()
                    .filter(o -> o.getOrderNo().toLowerCase().contains(s)
                            || o.getStatus().toLowerCase().contains(s))
                    .toList();
        }
        List<OrderDto> dtos = all.stream().map(this::toDto).toList();
        // ABAC: filter by channel scope
        dtos = dataPermissionService.filterByChannel(dtos, OrderDto::channel);
        int from = page * size;
        int to = Math.min(from + size, dtos.size());
        List<OrderDto> pageData = from < dtos.size() ? dtos.subList(from, to) : List.of();
        return Result.ok(new PageResult<>(pageData, dtos.size(), page, size, (long) to < dtos.size()), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:view")
    @GetMapping("/orders/{id}")
    public Result<OrderDetailDto> getOrder(@PathVariable Long id) {
        OrderEntity entity = orderRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.order.notFound")));
        List<OrderItemDto> items = orderItemRepository.findByOrderId(id).stream()
                .map(i -> new OrderItemDto(i.getId(), i.getSku(), i.getName(), i.getQuantity(), i.getUnitPrice(), i.getLineTotal(), i.getCurrency()))
                .toList();
        List<OrderStatusHistoryDto> history = orderStatusHistoryRepository.findByOrderIdOrderByCreatedAtDesc(id).stream()
                .map(h -> new OrderStatusHistoryDto(h.getId(), h.getFromStatus(), h.getToStatus(), h.getChangedBy(), h.getReason(), h.getCreatedAt() != null ? h.getCreatedAt().toString() : null))
                .toList();
        return Result.ok(toDetailDto(entity, items, history), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/orders")
    public Result<OrderDto> createOrder(@RequestBody Map<String, Object> request) {
        String orderNo = (String) request.get("orderNo");
        Long customerId = ((Number) request.get("customerId")).longValue();
        String currency = (String) request.getOrDefault("currency", "CNY");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) request.get("items");

        String channel = (String) request.get("channel");
        OrderEntity order = new OrderEntity();
        order.setOrderNo(orderNo != null ? orderNo : "ORD" + System.currentTimeMillis());
        order.setStatus("DRAFT");
        order.setCustomerId(customerId);
        order.setCurrency(currency);
        order.setChannel(channel);
        order.setTotalAmount(BigDecimal.ZERO);
        OrderEntity saved = orderRepository.save(order);

        BigDecimal total = BigDecimal.ZERO;
        if (items != null) {
            for (Map<String, Object> itemReq : items) {
                OrderItem item = new OrderItem();
                item.setOrderId(saved.getId());
                item.setSku((String) itemReq.get("sku"));
                item.setName((String) itemReq.get("name"));
                item.setQuantity((Integer) itemReq.get("quantity"));
                BigDecimal unitPrice = new BigDecimal(itemReq.get("unitPrice").toString());
                item.setUnitPrice(unitPrice);
                int qty = item.getQuantity();
                BigDecimal lineTotal = unitPrice.multiply(BigDecimal.valueOf(qty));
                item.setLineTotal(lineTotal);
                item.setCurrency(currency);
                orderItemRepository.save(item);
                total = total.add(lineTotal);
            }
        }
        saved.setTotalAmount(total);
        orderRepository.save(saved);

        recordStatusChange(saved.getId(), null, "DRAFT", "system", "Order created");
        businessMetrics.orderCreated();
        return Result.ok(toDto(saved), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/orders/{id}/confirm")
    public Result<OrderDto> confirmOrder(@PathVariable Long id) {
        OrderEntity entity = orderRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.order.notFound")));
        String fromStatus = entity.getStatus();
        if (!orderStateMachine.canTransition(fromStatus, "CONFIRMED")) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    msg("error.order.transitionNotAllowed", fromStatus, "CONFIRMED", orderStateMachine.getAllowedTransitions(fromStatus)));
        }
        entity.setStatus("CONFIRMED");
        String userId = UserContext.get() != null ? UserContext.get().getUserId() : "system";
        recordStatusChange(id, fromStatus, "CONFIRMED", userId, null);
        businessMetrics.orderConfirmed();
        return Result.ok(toDto(orderRepository.save(entity)), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/orders/{id}/cancel")
    public Result<OrderDto> cancelOrder(@PathVariable Long id, @RequestBody Map<String, String> request) {
        OrderEntity entity = orderRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.order.notFound")));
        String fromStatus = entity.getStatus();
        if (!orderStateMachine.canTransition(fromStatus, "CANCELLED")) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    msg("error.order.transitionNotAllowedSimple", fromStatus, "CANCELLED"));
        }
        entity.setStatus("CANCELLED");
        entity.setCancelReason(request.get("reason"));
        String userId = UserContext.get() != null ? UserContext.get().getUserId() : "system";
        recordStatusChange(id, fromStatus, "CANCELLED", userId, request.get("reason"));
        businessMetrics.orderCancelled();
        return Result.ok(toDto(orderRepository.save(entity)), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/orders/{id}/pay")
    public Result<OrderDto> payOrder(@PathVariable Long id) {
        OrderEntity entity = orderRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.order.notFound")));
        String fromStatus = entity.getStatus();
        if (!orderStateMachine.canTransition(fromStatus, "PAID")) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    msg("error.order.transitionNotAllowedSimple", fromStatus, "PAID"));
        }
        entity.setStatus("PAID");
        String userId = UserContext.get() != null ? UserContext.get().getUserId() : "system";
        recordStatusChange(id, fromStatus, "PAID", userId, null);
        return Result.ok(toDto(orderRepository.save(entity)), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/orders/batch-confirm")
    public Result<List<OrderDto>> batchConfirmOrders(@RequestBody List<Long> ids) {
        List<OrderDto> results = new ArrayList<>();
        String userId = UserContext.get() != null ? UserContext.get().getUserId() : "system";
        for (Long id : ids) {
            OrderEntity entity = orderRepository.findById(id)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.order.notFoundWithId", id)));
            String fromStatus = entity.getStatus();
            if (!orderStateMachine.canTransition(fromStatus, "CONFIRMED")) continue;
            entity.setStatus("CONFIRMED");
            recordStatusChange(id, fromStatus, "CONFIRMED", userId, null);
            results.add(toDto(orderRepository.save(entity)));
        }
        return Result.ok(results, TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/orders/batch-cancel")
    public Result<List<OrderDto>> batchCancelOrders(@RequestBody Map<String, Object> request) {
        @SuppressWarnings("unchecked")
        List<Integer> idInts = (List<Integer>) request.get("ids");
        String reason = (String) request.get("reason");
        List<OrderDto> results = new ArrayList<>();
        String userId = UserContext.get() != null ? UserContext.get().getUserId() : "system";
        for (Integer idInt : idInts) {
            Long id = idInt.longValue();
            OrderEntity entity = orderRepository.findById(id)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.order.notFoundWithId", id)));
            String fromStatus = entity.getStatus();
            if (!orderStateMachine.canTransition(fromStatus, "CANCELLED")) continue;
            entity.setStatus("CANCELLED");
            entity.setCancelReason(reason);
            recordStatusChange(id, fromStatus, "CANCELLED", userId, reason);
            results.add(toDto(orderRepository.save(entity)));
        }
        return Result.ok(results, TraceContext.getOrCreate());
    }

    private void recordStatusChange(Long orderId, String fromStatus, String toStatus, String changedBy, String reason) {
        OrderStatusHistory h = new OrderStatusHistory();
        h.setOrderId(orderId);
        h.setFromStatus(fromStatus);
        h.setToStatus(toStatus);
        h.setChangedBy(changedBy);
        h.setReason(reason);
        orderStatusHistoryRepository.save(h);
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

    @RequirePermission("oc:order:view")
    @GetMapping("/search/global")
    public Result<Map<String, List<?>>> globalSearch(@RequestParam(name = "q", required = false) String q) {
        String query = q != null ? q.toLowerCase() : "";
        // Invisible rows must not consume the five available result slots.
        List<OrderDto> orders = query.isEmpty() ? List.of() : orderRepository.findAll().stream()
                .filter(o -> dataPermissionService.canAccessChannel(o.getChannel()))
                .filter(o -> o.getOrderNo().toLowerCase().contains(query) || o.getStatus().toLowerCase().contains(query))
                .limit(5)
                .map(this::toDto)
                .toList();
        List<CustomerDto> customers = query.isEmpty() ? List.of() : customerRepository.findAll().stream()
                .filter(c -> dataPermissionService.canAccessStore(c.getStoreCode()))
                .filter(c -> c.getName().toLowerCase().contains(query)
                        || (c.getPhone() != null && c.getPhone().contains(query))
                        || c.getCustomerNo().toLowerCase().contains(query))
                .limit(5)
                .map(this::toDto)
                .toList();
        List<ProductDto> products = query.isEmpty() ? List.of() : productRepository.findAll().stream()
                .filter(p -> p.getSku().toLowerCase().contains(query) || p.getName().toLowerCase().contains(query))
                .map(this::toDto)
                .limit(5)
                .toList();
        return Result.ok(Map.of("orders", orders, "customers", customers, "products", products), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:payment:view")
    @GetMapping("/payments")
    public Result<PageResult<PaymentDto>> listPayments(
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "10") int size,
            @RequestParam(name = "status", required = false) String status) {

        List<Payment> all = status != null && !status.isEmpty()
                ? paymentRepository.findByStatusOrderByCreatedAtDesc(status)
                : paymentRepository.findAll();
        List<PaymentDto> dtos = all.stream().map(this::toDto).toList();
        int from = page * size;
        int to = Math.min(from + size, dtos.size());
        List<PaymentDto> pageData = from < dtos.size() ? dtos.subList(from, to) : List.of();
        return Result.ok(new PageResult<>(pageData, dtos.size(), page, size, (long) to < dtos.size()), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:payment:view")
    @GetMapping("/payments/{id}")
    public Result<PaymentDetailDto> getPayment(@PathVariable Long id) {
        Payment payment = paymentRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.payment.notFound")));
        List<PaymentTransactionDto> txs = paymentTransactionRepository.findByPaymentIdOrderByCreatedAtDesc(id).stream()
                .map(t -> new PaymentTransactionDto(t.getId(), t.getTxNo(), t.getType(), t.getStatus(), t.getAmount(), t.getCurrency(), t.getGatewayResponse(), t.getCreatedAt() != null ? t.getCreatedAt().toString() : null))
                .toList();
        return Result.ok(toDetailDto(payment, txs), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:payment:handle")
    @PostMapping("/payments")
    public Result<PaymentDto> createPayment(@RequestBody Map<String, Object> request) {
        String paymentNo = (String) request.get("paymentNo");
        String orderNo = (String) request.get("orderNo");
        BigDecimal amount = new BigDecimal(request.get("amount").toString());
        String currency = (String) request.getOrDefault("currency", "CNY");
        String method = (String) request.get("paymentMethod");

        Payment p = new Payment();
        p.setPaymentNo(paymentNo != null ? paymentNo : "PAY" + System.currentTimeMillis());
        p.setOrderNo(orderNo);
        p.setAmount(amount);
        p.setCurrency(currency);
        p.setStatus("CREATED");
        p.setPaymentMethod(method);
        Payment saved = paymentRepository.save(p);

        PaymentTransaction tx = new PaymentTransaction();
        tx.setPaymentId(saved.getId());
        tx.setTxNo(saved.getPaymentNo() + "-TX001");
        tx.setType("CREATE");
        tx.setStatus("SUCCESS");
        tx.setAmount(amount);
        tx.setCurrency(currency);
        tx.setGatewayResponse("Payment created");
        paymentTransactionRepository.save(tx);
        businessMetrics.paymentSuccess(method);
        audit("PAYMENT", String.valueOf(saved.getId()), "CREATE", "SUCCESS", null, saved.getStatus());

        return Result.ok(toDto(saved), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:payment:handle")
    @PostMapping("/payments/{id}/initiate")
    public Result<PaymentDto> initiatePayment(@PathVariable Long id) {
        Payment p = paymentRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.payment.notFound")));
        if (!"CREATED".equals(p.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, msg("error.payment.onlyCreatedCanInitiate"));
        }
        p.setStatus("PAYING");
        Payment saved = paymentRepository.save(p);

        PaymentTransaction tx = new PaymentTransaction();
        tx.setPaymentId(saved.getId());
        tx.setTxNo(saved.getPaymentNo() + "-TX002");
        tx.setType("INITIATE");
        tx.setStatus("SUCCESS");
        tx.setAmount(saved.getAmount());
        tx.setCurrency(saved.getCurrency());
        tx.setGatewayResponse("Gateway redirect issued");
        paymentTransactionRepository.save(tx);
        audit("PAYMENT", String.valueOf(saved.getId()), "INITIATE", "SUCCESS", "CREATED", "PAYING");

        return Result.ok(toDto(saved), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:payment:handle")
    @PostMapping("/payments/{id}/callback")
    public Result<PaymentDto> callbackPayment(@PathVariable Long id, @RequestBody Map<String, String> request) {
        Payment p = paymentRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.payment.notFound")));
        if (!"PAYING".equals(p.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, msg("error.payment.onlyPayingCanCallback"));
        }
        String result = request.getOrDefault("result", "SUCCESS");
        p.setStatus(result);
        if ("SUCCESS".equals(result)) {
            p.setPaidAt(LocalDateTime.now());
        }
        Payment saved = paymentRepository.save(p);

        PaymentTransaction tx = new PaymentTransaction();
        tx.setPaymentId(saved.getId());
        tx.setTxNo(saved.getPaymentNo() + "-TX003");
        tx.setType("CALLBACK");
        tx.setStatus(result);
        tx.setAmount(saved.getAmount());
        tx.setCurrency(saved.getCurrency());
        tx.setGatewayResponse(request.getOrDefault("gatewayResponse", "Callback received"));
        paymentTransactionRepository.save(tx);
        audit("PAYMENT", String.valueOf(saved.getId()), "CALLBACK", result, "PAYING", saved.getStatus());

        return Result.ok(toDto(saved), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:payment:handle")
    @PostMapping("/payments/{id}/refund")
    public Result<PaymentDto> refundPayment(@PathVariable Long id, @RequestBody Map<String, String> request) {
        Payment p = paymentRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.payment.notFound")));
        if (!"SUCCESS".equals(p.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, msg("error.payment.onlySuccessCanRefund"));
        }
        p.setStatus("REFUNDED");
        Payment saved = paymentRepository.save(p);

        PaymentTransaction tx = new PaymentTransaction();
        tx.setPaymentId(saved.getId());
        tx.setTxNo(saved.getPaymentNo() + "-TX004");
        tx.setType("REFUND");
        tx.setStatus("SUCCESS");
        tx.setAmount(saved.getAmount().negate());
        tx.setCurrency(saved.getCurrency());
        tx.setGatewayResponse(request.getOrDefault("reason", "Customer refund"));
        paymentTransactionRepository.save(tx);
        audit("PAYMENT", String.valueOf(saved.getId()), "REFUND", "SUCCESS", "SUCCESS", "REFUNDED");

        return Result.ok(toDto(saved), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:inventory:view")
    @GetMapping("/inventory")
    public Result<PageResult<InventoryDto>> listInventory(
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "10") int size) {

        List<Stock> all = stockRepository.findAll();
        List<InventoryDto> dtos = all.stream().map(this::toDto).toList();
        // ABAC: filter by warehouse/store scope
        dtos = dataPermissionService.filterByStore(dtos, InventoryDto::warehouseCode);
        int from = page * size;
        int to = Math.min(from + size, dtos.size());
        List<InventoryDto> pageData = from < dtos.size() ? dtos.subList(from, to) : List.of();
        return Result.ok(new PageResult<>(pageData, dtos.size(), page, size, (long) to < dtos.size()), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:inventory:handle")
    @PostMapping("/inventory/reserve")
    public Result<ReservationDto> reserveInventory(@RequestBody Map<String, Object> request) {
        String orderNo = (String) request.get("orderNo");
        String sku = (String) request.get("sku");
        Integer quantity = (Integer) request.get("quantity");
        String warehouseCode = (String) request.get("warehouseCode");

        Stock stock = stockRepository.findAll().stream()
                .filter(s -> s.getSku().equals(sku) && s.getWarehouseCode().equals(warehouseCode))
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.stock.notFound")));

        if (stock.getAvailableQty() < quantity) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, msg("error.stock.insufficient"));
        }

        stock.setAvailableQty(stock.getAvailableQty() - quantity);
        stock.setReservedQty(stock.getReservedQty() + quantity);
        stockRepository.save(stock);

        Reservation r = new Reservation();
        r.setReservationNo("RES" + System.currentTimeMillis());
        r.setOrderNo(orderNo);
        r.setSku(sku);
        r.setQuantity(quantity);
        r.setStatus("RESERVED");
        r.setWarehouseCode(warehouseCode);
        Reservation saved = reservationRepository.save(r);
        businessMetrics.inventoryReserved();
        audit("INVENTORY", saved.getReservationNo(), "RESERVE", "SUCCESS", null, "RESERVED");

        return Result.ok(toDto(saved), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:inventory:handle")
    @PostMapping("/inventory/release")
    public Result<ReservationDto> releaseInventory(@RequestBody Map<String, Object> request) {
        String reservationNo = (String) request.get("reservationNo");
        Reservation r = reservationRepository.findAll().stream()
                .filter(res -> res.getReservationNo().equals(reservationNo))
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.reservation.notFound")));

        if (!"RESERVED".equals(r.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, msg("error.reservation.onlyReservedCanRelease"));
        }

        Stock stock = stockRepository.findAll().stream()
                .filter(s -> s.getSku().equals(r.getSku()) && s.getWarehouseCode().equals(r.getWarehouseCode()))
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.stock.notFound")));

        stock.setAvailableQty(stock.getAvailableQty() + r.getQuantity());
        stock.setReservedQty(stock.getReservedQty() - r.getQuantity());
        stockRepository.save(stock);

        r.setStatus("RELEASED");
        Reservation saved = reservationRepository.save(r);
        businessMetrics.inventoryReleased();
        audit("INVENTORY", saved.getReservationNo(), "RELEASE", "SUCCESS", "RESERVED", "RELEASED");
        return Result.ok(toDto(saved), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:inventory:handle")
    @PostMapping("/inventory/confirm")
    public Result<ReservationDto> confirmReservation(@RequestBody Map<String, Object> request) {
        String reservationNo = (String) request.get("reservationNo");
        Reservation r = reservationRepository.findAll().stream()
                .filter(res -> res.getReservationNo().equals(reservationNo))
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.reservation.notFound")));

        if (!"RESERVED".equals(r.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, msg("error.reservation.onlyReservedCanConfirm"));
        }

        Stock stock = stockRepository.findAll().stream()
                .filter(s -> s.getSku().equals(r.getSku()) && s.getWarehouseCode().equals(r.getWarehouseCode()))
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.stock.notFound")));

        stock.setReservedQty(stock.getReservedQty() - r.getQuantity());
        stock.setLockedQty(stock.getLockedQty() + r.getQuantity());
        stockRepository.save(stock);

        r.setStatus("CONFIRMED");
        Reservation saved = reservationRepository.save(r);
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
        List<Reservation> all = status != null && !status.isEmpty()
                ? reservationRepository.findByStatus(status)
                : reservationRepository.findAll();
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
        SagaInstance saga = sagaService.startOrderSaga(orderId);
        businessMetrics.sagaStarted(saga.getSagaType());
        return Result.ok(toDto(saga), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/sagas/{id}/resume")
    public Result<SagaInstanceDto> resumeSaga(@PathVariable Long id, @RequestBody Map<String, Object> request) {
        boolean approved = Boolean.TRUE.equals(request.get("approved"));
        String reviewer = (String) request.getOrDefault("reviewer", "system");
        SagaInstance saga = sagaService.resumeSagaAfterReview(id, approved, reviewer);
        if ("COMPLETED".equals(saga.getStatus())) {
            businessMetrics.sagaCompleted(saga.getSagaType());
        } else if ("FAILED".equals(saga.getStatus())) {
            businessMetrics.sagaFailed(saga.getSagaType(), "review_rejected");
        }
        return Result.ok(toDto(saga), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:payment:handle")
    @PostMapping("/sagas/payment-callback/{orderNo}")
    public Result<SagaInstanceDto> sagaPaymentCallback(@PathVariable String orderNo, @RequestBody Map<String, String> request) {
        boolean success = "SUCCESS".equalsIgnoreCase(request.getOrDefault("result", "SUCCESS"));
        SagaInstance saga = sagaService.handlePaymentCallback(orderNo, success);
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
        List<SagaInstance> all = status != null && !status.isEmpty()
                ? sagaInstanceRepository.findByStatusOrderByCreatedAtDesc(status)
                : sagaInstanceRepository.findAll();
        List<SagaInstanceDto> dtos = all.stream().map(this::toDto).toList();
        int from = page * size;
        int to = Math.min(from + size, dtos.size());
        List<SagaInstanceDto> pageData = from < dtos.size() ? dtos.subList(from, to) : List.of();
        return Result.ok(new PageResult<>(pageData, dtos.size(), page, size, (long) to < dtos.size()), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:view")
    @GetMapping("/sagas/{id}")
    public Result<SagaDetailDto> getSaga(@PathVariable Long id) {
        SagaInstance saga = sagaInstanceRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.saga.notFound")));
        List<SagaStepLogDto> steps = sagaStepLogRepository.findBySagaInstanceIdOrderBySequenceAsc(id).stream()
                .map(this::toDto)
                .toList();
        return Result.ok(new SagaDetailDto(toDto(saga), steps), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:view")
    @GetMapping("/sagas/order/{orderNo}")
    public Result<PageResult<SagaInstanceDto>> getSagasByOrder(@PathVariable String orderNo,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        List<SagaInstanceDto> dtos = sagaInstanceRepository.findByOrderNo(orderNo).stream()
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

    // ---- Saga Definition Management (Visual Designer) ----
    // Proxied to saga-orchestrator-service for single source of truth

    @RequirePermission("sc:config:view")
    @GetMapping("/sagas/definitions")
    @SuppressWarnings("unchecked")
    public Result<PageResult<Map<String, Object>>> listSagaDefinitions(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        List<Map<String, Object>> definitions = sagaOrchestratorClient.listDefinitions().block();
        return Result.ok(paginate(definitions != null ? definitions : List.of(), page, size), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:view")
    @GetMapping("/sagas/definitions/{type}")
    @SuppressWarnings("unchecked")
    public Result<Map<String, Object>> getSagaDefinitionDetail(@PathVariable String type) {
        Map<String, Object> result = sagaOrchestratorClient.getDefinition(type).block();
        return Result.ok(result != null ? result : Map.of(), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:edit")
    @PostMapping("/sagas/definitions/{type}")
    @SuppressWarnings("unchecked")
    public Result<Map<String, Object>> saveSagaDefinition(
            @PathVariable String type,
            @RequestBody Map<String, String> request) {
        String yaml = request.getOrDefault("yaml", "");
        Map<String, Object> result = sagaOrchestratorClient.saveDefinition(type, yaml).block();
        return Result.ok(result != null ? result : Map.of("sagaType", type, "status", "saved"), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:edit")
    @DeleteMapping("/sagas/definitions/{type}")
    @SuppressWarnings("unchecked")
    public Result<Map<String, Object>> deleteSagaDefinition(@PathVariable String type) {
        Map<String, Object> result = sagaOrchestratorClient.deleteDefinition(type).block();
        return Result.ok(result != null ? result : Map.of("sagaType", type, "status", "deleted"), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/sagas/cancel/{orderId}")
    public Result<SagaInstanceDto> startCancelSaga(@PathVariable Long orderId, @RequestBody Map<String, String> request) {
        String reason = request.getOrDefault("reason", "Manual cancel");
        SagaInstance saga = sagaService.startCancelSaga(orderId, reason);
        businessMetrics.sagaStarted(saga.getSagaType());
        return Result.ok(toDto(saga), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/sagas/return/{orderId}")
    public Result<SagaInstanceDto> startReturnSaga(@PathVariable Long orderId, @RequestBody Map<String, String> request) {
        String reason = request.getOrDefault("reason", "Customer return");
        SagaInstance saga = sagaService.startReturnSaga(orderId, reason);
        businessMetrics.sagaStarted(saga.getSagaType());
        return Result.ok(toDto(saga), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/sagas/exchange/{orderId}")
    public Result<SagaInstanceDto> startExchangeSaga(@PathVariable Long orderId, @RequestBody Map<String, String> request) {
        String reason = request.getOrDefault("reason", "Customer exchange");
        SagaInstance saga = sagaService.startExchangeSaga(orderId, reason);
        businessMetrics.sagaStarted(saga.getSagaType());
        return Result.ok(toDto(saga), TraceContext.getOrCreate());
    }

    // ========== Risk Review Workbench APIs ==========

    @RequirePermission("oc:order:view")
    @GetMapping("/orders/risk-review")
    public Result<PageResult<OrderDto>> listRiskReviewOrders(
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "10") int size) {
        List<OrderEntity> all = orderRepository.findByStatusOrderByCreatedAtDesc("RISK_REVIEW");
        List<OrderDto> dtos = all.stream().map(this::toDto).toList();
        // ABAC: filter by channel scope
        dtos = dataPermissionService.filterByChannel(dtos, OrderDto::channel);
        int from = page * size;
        int to = Math.min(from + size, dtos.size());
        List<OrderDto> pageData = from < dtos.size() ? dtos.subList(from, to) : List.of();
        return Result.ok(new PageResult<>(pageData, dtos.size(), page, size, (long) to < dtos.size()), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/orders/{id}/risk-decision")
    public Result<OrderDto> riskDecision(@PathVariable Long id, @RequestBody Map<String, String> request) {
        OrderEntity entity = orderRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.order.notFound")));
        String decision = request.get("decision");
        String reason = request.get("reason");
        String reviewer = UserContext.get() != null ? UserContext.get().getUserId() : "system";

        if ("APPROVE".equals(decision)) {
            entity.setRiskDecision("REVIEW_APPROVED");
            entity.setEcomDecision("APPROVED");
            entity.setEcomComment(reason);
            // Find associated saga and resume
            sagaInstanceRepository.findByOrderNoAndStatusIn(entity.getOrderNo(), List.of("PAUSED_REVIEW"))
                    .ifPresent(saga -> sagaService.resumeSagaAfterReview(saga.getId(), true, reviewer));
        } else if ("REJECT".equals(decision)) {
            entity.setRiskDecision("REVIEW_REJECTED");
            entity.setEcomDecision("REJECTED");
            entity.setEcomComment(reason);
            sagaInstanceRepository.findByOrderNoAndStatusIn(entity.getOrderNo(), List.of("PAUSED_REVIEW"))
                    .ifPresent(saga -> sagaService.resumeSagaAfterReview(saga.getId(), false, reviewer));
        } else {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, msg("error.decision.invalid"));
        }

        recordStatusChange(id, entity.getStatus(), entity.getStatus(), reviewer, "Risk decision: " + decision);
        businessMetrics.riskReviewTriggered(decision);
        return Result.ok(toDto(orderRepository.save(entity)), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:audit:view")
    @GetMapping("/audit-logs")
    public Result<Page<AuditLog>> listAuditLogs(
            @RequestParam(name = "entityType", required = false) String entityType,
            @RequestParam(name = "entityId", required = false) String entityId,
            @RequestParam(name = "operator", required = false) String operator,
            @RequestParam(name = "startDate", required = false) LocalDateTime startDate,
            @RequestParam(name = "endDate", required = false) LocalDateTime endDate,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {

        PageRequest pageable = PageRequest.of(page, size);
        if (entityType != null && entityId != null) {
            return Result.ok(auditService.findByEntity(entityType, entityId, pageable), TraceContext.getOrCreate());
        }
        if (operator != null) {
            return Result.ok(auditService.findByOperator(operator, pageable), TraceContext.getOrCreate());
        }
        if (startDate != null && endDate != null) {
            return Result.ok(auditService.findByTimeRange(startDate, endDate, pageable), TraceContext.getOrCreate());
        }
        return Result.ok(auditService.findByEntity("UNKNOWN", "-", pageable), TraceContext.getOrCreate());
    }

    // ========== P1: Unified Work Queue ==========

    @RequirePermission("oc:home:view")
    @GetMapping("/works")
    public Result<PageResult<WorkItemDto>> listWorks(
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "priority", required = false) String priority,
            @RequestParam(name = "resourceType", required = false) String resourceType,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "10") int size) {
        List<String> userRoles = UserContext.get() != null ? new ArrayList<>(UserContext.get().getRoles()) : List.of();
        boolean isSysAdmin = userRoles.contains("sys_admin");
        List<WorkItem> all = workItemRepository.findByStatusInOrderByPriorityAscSlaDeadlineAsc(List.of("pending", "claimed"));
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

    @RequirePermission("oc:home:view")
    @PostMapping("/works/{id}/claim")
    public Result<WorkItemDto> claimWork(@PathVariable Long id) {
        String userId = UserContext.get() != null ? UserContext.get().getUserId() : null;
        if (userId == null || userId.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, msg("error.auth.required"));
        }
        WorkItem item = workItemRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.workItem.notFound")));
        if (!"pending".equals(item.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, msg("error.workItem.notAvailable"));
        }
        List<String> userRoles = UserContext.get() != null ? new ArrayList<>(UserContext.get().getRoles()) : List.of();
        if (userRoles == null || userRoles.isEmpty() || !hasAnyRole(item.getRequiredRoles(), userRoles)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, msg("error.workItem.roleNotEligible"));
        }
        item.setStatus("claimed");
        item.setAssignee(userId);
        item.setLockHolder(userId);
        item.setLockExpiredAt(LocalDateTime.now().plusMinutes(15));
        WorkItem saved = workItemRepository.save(item);
        audit("WORK_ITEM", String.valueOf(id), "CLAIM", "SUCCESS", "pending", "claimed");
        return Result.ok(toDto(saved), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:home:view")
    @PostMapping("/works/{id}/release")
    public Result<WorkItemDto> releaseWork(@PathVariable Long id) {
        String userId = UserContext.get() != null ? UserContext.get().getUserId() : null;
        WorkItem item = workItemRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.workItem.notFound")));
        if (!userId.equals(item.getLockHolder())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, msg("error.workItem.onlyLockHolderCanRelease"));
        }
        item.setStatus("pending");
        item.setAssignee(null);
        item.setLockHolder(null);
        item.setLockExpiredAt(null);
        WorkItem saved = workItemRepository.save(item);
        audit("WORK_ITEM", String.valueOf(id), "RELEASE", "SUCCESS", "claimed", "pending");
        return Result.ok(toDto(saved), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:home:view")
    @PostMapping("/works/{id}/delegate")
    public Result<WorkItemDto> delegateWork(@PathVariable Long id, @RequestBody Map<String, String> request) {
        String userId = UserContext.get() != null ? UserContext.get().getUserId() : null;
        String delegateTo = request.get("delegateTo");
        if (delegateTo == null || delegateTo.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, msg("error.workItem.delegateToRequired"));
        }
        WorkItem item = workItemRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.workItem.notFound")));
        if (!userId.equals(item.getLockHolder())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, msg("error.workItem.onlyLockHolderCanDelegate"));
        }
        item.setAssignee(delegateTo);
        item.setLockHolder(delegateTo);
        item.setLockExpiredAt(LocalDateTime.now().plusMinutes(15));
        WorkItem saved = workItemRepository.save(item);
        audit("WORK_ITEM", String.valueOf(id), "DELEGATE", "SUCCESS", item.getAssignee(), delegateTo);
        return Result.ok(toDto(saved), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:home:view")
    @GetMapping("/works/{id}/allowed-actions")
    public Result<PageResult<String>> allowedActions(@PathVariable Long id,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        String userId = UserContext.get() != null ? UserContext.get().getUserId() : null;
        List<String> userRoles = UserContext.get() != null ? new ArrayList<>(UserContext.get().getRoles()) : List.of();
        WorkItem item = workItemRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.workItem.notFound")));
        List<String> actions = allowedActionsBuilder.forWorkItem(item, userId, userRoles);
        return Result.ok(paginate(actions, page, size), TraceContext.getOrCreate());
    }

    // ========== P1: Approval (real persistence) ==========

    @RequirePermission("oc:order:intercept")
    @GetMapping("/approvals")
    public Result<PageResult<ApprovalDto>> listApprovals(
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "10") int size,
            @RequestParam(name = "status", required = false) String status) {
        List<Approval> approvals;
        if (status != null && !status.isEmpty()) {
            approvals = approvalRepository.findByStatusOrderByRequestedAtDesc(status);
        } else {
            approvals = approvalRepository.findAllByOrderByRequestedAtDesc();
        }
        List<ApprovalDto> dtos = approvals.stream().map(this::toDto).toList();
        int from = page * size;
        int to = Math.min(from + size, dtos.size());
        List<ApprovalDto> pageData = from < dtos.size() ? dtos.subList(from, to) : List.of();
        return Result.ok(new PageResult<>(pageData, dtos.size(), page, size, (long) to < dtos.size()), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:intercept")
    @GetMapping("/approvals/{id}/history")
    public Result<PageResult<ApprovalHistoryDto>> getApprovalHistory(@PathVariable Long id,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        approvalRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.approval.notFound")));
        List<ApprovalHistoryDto> history = approvalHistoryRepository.findByApprovalIdOrderByCreatedAtAsc(id)
                .stream().map(this::toDto).toList();
        return Result.ok(paginate(history, page, size), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/approvals/{id}/submit")
    public Result<ApprovalDto> submitApproval(@PathVariable Long id, @RequestBody Map<String, String> request) {
        String userId = UserContext.get() != null ? UserContext.get().getUserId() : null;
        Approval approval = approvalRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.approval.notFound")));
        if (!"PENDING".equals(approval.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, msg("error.approval.notPending"));
        }
        String fromStatus = approval.getStatus();
        approval.setStatus("OPS_REVIEW");
        approval.setComment(request.get("comment"));
        approvalRepository.save(approval);
        saveHistory(id, fromStatus, "OPS_REVIEW", userId, "ops", request.get("comment"));
        audit("APPROVAL", String.valueOf(id), "SUBMIT", "SUCCESS", fromStatus, "OPS_REVIEW");
        log.info("Approval {} submitted for ops review by {}", id, userId);
        return Result.ok(toDto(approval), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:intercept")
    @PostMapping("/approvals/{id}/review")
    public Result<ApprovalDto> reviewApproval(@PathVariable Long id, @RequestBody Map<String, String> request) {
        String userId = UserContext.get() != null ? UserContext.get().getUserId() : null;
        List<String> userRoles = UserContext.get() != null ? new ArrayList<>(UserContext.get().getRoles()) : List.of();
        Approval approval = approvalRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.approval.notFound")));
        String action = request.get("action"); // "pass" or "reject"
        String fromStatus = approval.getStatus();

        if ("OPS_REVIEW".equals(fromStatus)) {
            if (!userRoles.contains("ops_lead") && !userRoles.contains("sys_admin")) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, msg("error.approval.opsLeadRequired"));
            }
            if ("pass".equals(action)) {
                approval.setStatus("FIN_REVIEW");
            } else {
                approval.setStatus("REJECTED");
                approval.setApprover(userId);
                approval.setApprovedAt(LocalDateTime.now());
            }
        } else if ("FIN_REVIEW".equals(fromStatus)) {
            if (!userRoles.contains("fin") && !userRoles.contains("sys_admin")) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, msg("error.approval.finRequired"));
            }
            if ("pass".equals(action)) {
                approval.setStatus("APPROVED");
            } else {
                approval.setStatus("REJECTED");
            }
            approval.setApprover(userId);
            approval.setApprovedAt(LocalDateTime.now());
        } else {
            throw new ResponseStatusException(HttpStatus.CONFLICT, msg("error.approval.notReviewable", fromStatus));
        }
        approval.setComment(request.get("comment"));
        approvalRepository.save(approval);
        saveHistory(id, fromStatus, approval.getStatus(), userId,
                userRoles.contains("fin") ? "fin" : "ops_lead", request.get("comment"));
        audit("APPROVAL", String.valueOf(id), "REVIEW", "SUCCESS", fromStatus, approval.getStatus());
        log.info("Approval {} reviewed by {}: {} -> {}", id, userId, fromStatus, approval.getStatus());
        return Result.ok(toDto(approval), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:intercept")
    @PostMapping("/approvals/{id}/approve")
    public Result<Void> approve(@PathVariable Long id, @RequestBody Map<String, String> request) {
        String userId = UserContext.get() != null ? UserContext.get().getUserId() : null;
        Approval approval = approvalRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.approval.notFound")));
        if (!"PENDING".equals(approval.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, msg("error.approval.alreadyProcessed"));
        }
        String fromStatus = approval.getStatus();
        approval.setStatus("APPROVED");
        approval.setApprover(userId);
        approval.setApprovedAt(LocalDateTime.now());
        approval.setComment(request.get("comment"));
        approvalRepository.save(approval);
        saveHistory(id, fromStatus, "APPROVED", userId, null, request.get("comment"));
        audit("APPROVAL", String.valueOf(id), "APPROVE", "SUCCESS", fromStatus, "APPROVED");
        log.info("Approval {} approved by {}", id, userId);
        return Result.ok(TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:intercept")
    @PostMapping("/approvals/{id}/reject")
    public Result<Void> reject(@PathVariable Long id, @RequestBody Map<String, String> request) {
        String userId = UserContext.get() != null ? UserContext.get().getUserId() : null;
        Approval approval = approvalRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.approval.notFound")));
        if (!"PENDING".equals(approval.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, msg("error.approval.alreadyProcessed"));
        }
        String fromStatus = approval.getStatus();
        approval.setStatus("REJECTED");
        approval.setApprover(userId);
        approval.setApprovedAt(LocalDateTime.now());
        approval.setComment(request.get("reason"));
        approvalRepository.save(approval);
        saveHistory(id, fromStatus, "REJECTED", userId, null, request.get("reason"));
        audit("APPROVAL", String.valueOf(id), "REJECT", "SUCCESS", fromStatus, "REJECTED");
        log.info("Approval {} rejected by {}", id, userId);
        return Result.ok(TraceContext.getOrCreate());
    }

    private void saveHistory(Long approvalId, String fromStatus, String toStatus, String operator, String operatorRole, String comment) {
        ApprovalHistory h = new ApprovalHistory();
        h.setApprovalId(approvalId);
        h.setFromStatus(fromStatus);
        h.setToStatus(toStatus);
        h.setOperator(operator);
        h.setOperatorRole(operatorRole);
        h.setComment(comment);
        approvalHistoryRepository.save(h);
    }

    private void recordConfigApproval(String targetType, String targetNo, String summary) {
        String userId = UserContext.get() != null ? UserContext.get().getUserId() : "system";
        Approval approval = new Approval();
        approval.setApprovalNo("CFG-" + System.currentTimeMillis());
        approval.setType("CONFIG_CHANGE");
        approval.setTargetType(targetType);
        approval.setTargetNo(targetNo);
        approval.setRequester(userId);
        approval.setStatus("APPROVED");
        approval.setRequestedAt(LocalDateTime.now());
        approval.setApprovedAt(LocalDateTime.now());
        approval.setApprover(userId);
        approval.setComment(summary);
        Approval saved = approvalRepository.save(approval);
        saveHistory(saved.getId(), "PENDING", "APPROVED", userId, "sys_admin", summary);
    }

    // ========== P1: Care Ticket (JPA persisted) ==========

    @RequirePermission("oc:care:view")
    @GetMapping("/care-tickets")
    public Result<PageResult<CareTicketDto>> listCareTickets(
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "10") int size,
            @RequestParam(name = "status", required = false) String status) {
        List<CareTicket> all = status != null && !status.isEmpty()
                ? careTicketRepository.findByStatusOrderByCreatedAtDesc(status)
                : careTicketRepository.findByOrderByCreatedAtDesc();
        List<CareTicketDto> dtos = all.stream().map(this::toDto).toList();
        int from = page * size;
        int to = Math.min(from + size, dtos.size());
        List<CareTicketDto> pageData = from < dtos.size() ? dtos.subList(from, to) : List.of();
        return Result.ok(new PageResult<>(pageData, dtos.size(), page, size, (long) to < dtos.size()), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:care:view")
    @GetMapping("/care-tickets/{id}")
    public Result<CareTicketDto> getCareTicket(@PathVariable Long id) {
        CareTicket entity = careTicketRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.careTicket.notFound")));
        return Result.ok(toDto(entity), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:care:handle")
    @PostMapping("/care-tickets")
    public Result<CareTicketDto> createCareTicket(@RequestBody CareTicketDto dto) {
        CareTicket entity = new CareTicket();
        entity.setTicketNo("TKT" + System.currentTimeMillis());
        entity.setOrderNo(dto.orderNo());
        entity.setCustomerId(dto.customerId());
        entity.setType(dto.type());
        entity.setStatus("Open");
        entity.setPriority(dto.priority() != null ? dto.priority() : "P2");
        entity.setSubject(dto.subject());
        entity.setDescription(dto.description());
        entity.setAssignedTo(dto.assignedTo());
        entity.setReturnReason(dto.returnReason());
        CareTicket saved = careTicketRepository.save(entity);
        audit("CARE_TICKET", saved.getTicketNo(), "CREATE", "SUCCESS");
        return Result.ok(toDto(saved), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:care:handle")
    @PutMapping("/care-tickets/{id}")
    public Result<CareTicketDto> updateCareTicket(@PathVariable Long id, @RequestBody CareTicketDto dto) {
        CareTicket entity = careTicketRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.careTicket.notFound")));
        if (dto.status() != null && !dto.status().isEmpty()) {
            entity.setStatus(dto.status());
        }
        if (dto.assignedTo() != null) entity.setAssignedTo(dto.assignedTo());
        if (dto.description() != null) entity.setDescription(dto.description());
        if (dto.priority() != null) entity.setPriority(dto.priority());
        if (dto.subject() != null) entity.setSubject(dto.subject());
        if (dto.refundStatus() != null) entity.setRefundStatus(dto.refundStatus());
        CareTicket saved = careTicketRepository.save(entity);
        audit("CARE_TICKET", saved.getTicketNo(), "UPDATE", "SUCCESS");
        return Result.ok(toDto(saved), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:care:handle")
    @PostMapping("/care-tickets/batch-update-status")
    public Result<List<CareTicketDto>> batchUpdateCareTicketStatus(@RequestBody Map<String, Object> request) {
        @SuppressWarnings("unchecked")
        List<Integer> idInts = (List<Integer>) request.get("ids");
        String status = (String) request.get("status");
        List<CareTicketDto> results = new ArrayList<>();
        for (Integer idInt : idInts) {
            Long id = idInt.longValue();
            CareTicket entity = careTicketRepository.findById(id)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.careTicket.notFoundWithId", id)));
            entity.setStatus(status);
            results.add(toDto(careTicketRepository.save(entity)));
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
        List<ReconciliationRecord> all = status != null && !status.isEmpty()
                ? reconciliationRecordRepository.findByStatusOrderByCreatedAtDesc(status)
                : reconciliationRecordRepository.findByOrderByCreatedAtDesc();
        List<ReconciliationRecordDto> dtos = all.stream().map(this::toDto).toList();
        int from = page * size;
        int to = Math.min(from + size, dtos.size());
        List<ReconciliationRecordDto> pageData = from < dtos.size() ? dtos.subList(from, to) : List.of();
        return Result.ok(new PageResult<>(pageData, dtos.size(), page, size, (long) to < dtos.size()), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:rec:handle")
    @PostMapping("/reconciliation-records/{id}/confirm")
    public Result<ReconciliationRecordDto> confirmDiscrepancy(@PathVariable Long id, @RequestBody Map<String, String> request) {
        String userId = UserContext.get() != null ? UserContext.get().getUserId() : null;
        ReconciliationRecord entity = reconciliationRecordRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.record.notFound")));
        if (!"DISCREPANCY".equals(entity.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, msg("error.record.onlyDiscrepancyCanConfirm"));
        }
        entity.setStatus("CONFIRMED");
        entity.setConfirmedBy(userId);
        entity.setConfirmedAt(LocalDateTime.now());
        entity.setRemark(request.get("remark"));
        return Result.ok(toDto(reconciliationRecordRepository.save(entity)), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:rec:handle")
    @PostMapping("/reconciliation-records/{id}/adjust")
    public Result<ReconciliationRecordDto> adjustRecord(@PathVariable Long id, @RequestBody Map<String, String> request) {
        String userId = UserContext.get() != null ? UserContext.get().getUserId() : null;
        ReconciliationRecord entity = reconciliationRecordRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.record.notFound")));
        if (!"CONFIRMED".equals(entity.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, msg("error.record.onlyConfirmedCanAdjust"));
        }
        entity.setStatus("ADJUSTED");
        entity.setAdjustedBy(userId);
        entity.setAdjustedAt(LocalDateTime.now());
        entity.setRemark(request.get("remark"));
        return Result.ok(toDto(reconciliationRecordRepository.save(entity)), TraceContext.getOrCreate());
    }

    @RequirePermission("ic:rec:handle")
    @PostMapping("/reconciliation-records/{id}/close")
    public Result<ReconciliationRecordDto> closeRecord(@PathVariable Long id, @RequestBody Map<String, String> request) {
        String userId = UserContext.get() != null ? UserContext.get().getUserId() : null;
        ReconciliationRecord entity = reconciliationRecordRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.record.notFound")));
        if (!"ADJUSTED".equals(entity.getStatus()) && !"MATCHED".equals(entity.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, msg("error.record.onlyAdjustedOrMatchedCanClose"));
        }
        entity.setStatus("CLOSED");
        entity.setClosedBy(userId);
        entity.setClosedAt(LocalDateTime.now());
        entity.setRemark(request.get("remark"));
        return Result.ok(toDto(reconciliationRecordRepository.save(entity)), TraceContext.getOrCreate());
    }

    // ========== AV: Real observability based on DB ==========

    @RequirePermission("dc:dashboard:view")
    @GetMapping("/av/traces")
    public Result<PageResult<AvTraceSpanDto>> getAvTraces(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        List<AvTraceSpanDto> spans = new ArrayList<>();
        List<SagaInstance> sagas = sagaInstanceRepository.findTop20ByOrderByCreatedAtDesc();
        int idx = 0;
        for (SagaInstance saga : sagas) {
            String rootId = "saga-" + saga.getId();
            spans.add(new AvTraceSpanDto(rootId, saga.getSagaType(), "saga-orchestrator", "saga", 0, 0,
                    "RUNNING".equals(saga.getStatus()) ? "ok" : "COMPLETED".equals(saga.getStatus()) ? "ok" : "error",
                    null, null));
            List<SagaStepLog> steps = sagaStepLogRepository.findBySagaInstanceIdOrderBySequenceAsc(saga.getId());
            for (SagaStepLog step : steps) {
                idx++;
                String sid = rootId + "-" + idx;
                String svc = step.getStepName() != null ? step.getStepName().replaceAll("([a-z])([A-Z])", "$1-$2").toLowerCase() + "-service" : "unknown";
                int dur = step.getStartedAt() != null && step.getCompletedAt() != null
                        ? (int) java.time.Duration.between(step.getStartedAt(), step.getCompletedAt()).toMillis()
                        : 50;
                spans.add(new AvTraceSpanDto(sid, step.getStepName(), svc, "grpc",
                        step.getSequence() != null ? step.getSequence() * 10 : 0, Math.max(dur, 1),
                        "SUCCESS".equals(step.getStatus()) ? "ok" : "error",
                        null, rootId));
            }
        }
        return Result.ok(paginate(spans, page, size), TraceContext.getOrCreate());
    }

    @RequirePermission("dc:dashboard:view")
    @GetMapping("/av/metrics")
    public Result<Map<String, Object>> getAvMetrics() {
        LocalDateTime since24h = LocalDateTime.now().minusHours(24);
        long orders24h = orderRepository.countByCreatedAtAfter(since24h);
        long payments24h = paymentRepository.countByCreatedAtAfter(since24h);
        long successPayments24h = paymentRepository.countByStatusAndCreatedAtAfter("SUCCESS", since24h);
        java.math.BigDecimal avgOrderAmount = orderRepository.avgTotalAmountSince(since24h);
        long activeSagas = sagaInstanceRepository.countByStatus("RUNNING");
        long pendingApprovals = approvalRepository.countByStatus("PENDING");
        long openTickets = careTicketRepository.countByStatus("Open");
        long discrepancyRecords = reconciliationRecordRepository.countByStatus("DISCREPANCY");

        double paymentSuccessRate = payments24h > 0 ? (double) successPayments24h / payments24h : 0.0;

        Map<String, Object> metrics = new HashMap<>();
        metrics.put("totalOrders24h", orders24h);
        metrics.put("totalPayments24h", payments24h);
        metrics.put("paymentSuccessRate", Math.round(paymentSuccessRate * 10000) / 100.0);
        metrics.put("avgOrderAmount24h", avgOrderAmount != null ? avgOrderAmount.doubleValue() : 0.0);
        metrics.put("activeSagaInstances", activeSagas);
        metrics.put("pendingApprovals", pendingApprovals);
        metrics.put("openCareTickets", openTickets);
        metrics.put("discrepancyRecords", discrepancyRecords);
        metrics.put("timestamp", LocalDateTime.now().toString());
        return Result.ok(metrics, TraceContext.getOrCreate());
    }

    @RequirePermission("dc:dashboard:view")
    @GetMapping("/av/logs")
    public Result<PageResult<AvLogDto>> getAvLogs(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        List<AuditLog> auditLogs = auditLogRepository.findRecent(PageRequest.of(0, 100));
        List<AvLogDto> logs = auditLogs.stream().map(a -> {
            String level = "SUCCESS".equals(a.getResult()) ? "INFO" : "FAIL".equals(a.getResult()) || "FAILED".equals(a.getResult()) ? "ERROR" : "WARN";
            String svc = a.getEntityType() != null ? a.getEntityType().toLowerCase().replace("_", "-") + "-service" : "platform";
            String msg = a.getAction() + " " + a.getEntityType() + ":" + a.getEntityId();
            return new AvLogDto(a.getCreatedAt() != null ? a.getCreatedAt().toString() : LocalDateTime.now().toString(), level, svc, msg);
        }).toList();
        return Result.ok(paginate(logs, page, size), TraceContext.getOrCreate());
    }

    // ========== Phase 1: Configuration CRUD (JPA persisted) ==========

    @RequirePermission("sc:config:view")
    @GetMapping("/feature-flags")
    public Result<PageResult<FeatureFlagDto>> listFeatureFlags(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        return Result.ok(paginate(featureFlagRepository.findAll().stream().map(this::toDto).toList(), page, size), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:edit")
    @PostMapping("/feature-flags")
    public Result<FeatureFlagDto> createFeatureFlag(@RequestBody FeatureFlagDto dto) {
        FeatureFlag entity = new FeatureFlag();
        entity.setFlagKey(dto.flagKey());
        entity.setName(dto.name());
        entity.setEnabled(dto.enabled());
        entity.setGrayScalePercent(dto.grayScalePercent());
        entity.setWhiteList(dto.whiteList());
        entity.setDescription(dto.description());
        FeatureFlag saved = featureFlagRepository.save(entity);
        audit("FEATURE_FLAG", String.valueOf(saved.getId()), "CREATE", "SUCCESS");
        return Result.ok(toDto(saved), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:edit")
    @PutMapping("/feature-flags/{id}")
    public Result<FeatureFlagDto> updateFeatureFlag(@PathVariable Long id, @RequestBody FeatureFlagDto dto) {
        FeatureFlag entity = featureFlagRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.featureFlag.notFound")));
        entity.setFlagKey(dto.flagKey());
        entity.setName(dto.name());
        entity.setEnabled(dto.enabled());
        entity.setGrayScalePercent(dto.grayScalePercent());
        entity.setWhiteList(dto.whiteList());
        entity.setDescription(dto.description());
        FeatureFlag saved = featureFlagRepository.save(entity);
        audit("FEATURE_FLAG", String.valueOf(saved.getId()), "UPDATE", "SUCCESS");
        recordConfigApproval("FEATURE_FLAG", String.valueOf(saved.getId()), "Updated feature flag: " + saved.getFlagKey());
        return Result.ok(toDto(saved), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:edit")
    @DeleteMapping("/feature-flags/{id}")
    public Result<Void> deleteFeatureFlag(@PathVariable Long id) {
        featureFlagRepository.deleteById(id);
        audit("FEATURE_FLAG", String.valueOf(id), "DELETE", "SUCCESS");
        recordConfigApproval("FEATURE_FLAG", String.valueOf(id), "Deleted feature flag #" + id);
        return Result.ok(TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:view")
    @GetMapping("/config-entries")
    public Result<PageResult<ConfigEntryDto>> listConfigEntries(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        return Result.ok(paginate(configEntryRepository.findAll().stream().map(this::toDto).toList(), page, size), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:edit")
    @PostMapping("/config-entries")
    public Result<ConfigEntryDto> createConfigEntry(@RequestBody ConfigEntryDto dto) {
        ConfigEntry entity = new ConfigEntry();
        entity.setConfigKey(dto.configKey());
        entity.setConfigValue(dto.configValue());
        entity.setScope(dto.scope());
        entity.setDescription(dto.description());
        entity.setVersion(1);
        ConfigEntry saved = configEntryRepository.save(entity);
        audit("CONFIG_ENTRY", String.valueOf(saved.getId()), "CREATE", "SUCCESS");
        return Result.ok(toDto(saved), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:edit")
    @PutMapping("/config-entries/{id}")
    public Result<ConfigEntryDto> updateConfigEntry(@PathVariable Long id, @RequestBody ConfigEntryDto dto) {
        ConfigEntry entity = configEntryRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.configEntry.notFound")));
        entity.setConfigKey(dto.configKey());
        entity.setConfigValue(dto.configValue());
        entity.setScope(dto.scope());
        entity.setDescription(dto.description());
        entity.setVersion(entity.getVersion() + 1);
        ConfigEntry saved = configEntryRepository.save(entity);
        audit("CONFIG_ENTRY", String.valueOf(saved.getId()), "UPDATE", "SUCCESS");
        recordConfigApproval("CONFIG_ENTRY", String.valueOf(saved.getId()), "Updated config: " + saved.getConfigKey() + " = " + saved.getConfigValue());
        return Result.ok(toDto(saved), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:edit")
    @DeleteMapping("/config-entries/{id}")
    public Result<Void> deleteConfigEntry(@PathVariable Long id) {
        configEntryRepository.deleteById(id);
        audit("CONFIG_ENTRY", String.valueOf(id), "DELETE", "SUCCESS");
        recordConfigApproval("CONFIG_ENTRY", String.valueOf(id), "Deleted config entry #" + id);
        return Result.ok(TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:view")
    @GetMapping("/referentials")
    public Result<PageResult<ReferentialDto>> listReferentials(
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "10") int size,
            @RequestParam(name = "category", required = false) String category) {
        List<Referential> entities = category != null && !category.isEmpty()
                ? referentialRepository.findByCategory(category)
                : referentialRepository.findAll();
        List<ReferentialDto> dtos = entities.stream().map(this::toDto).toList();
        return Result.ok(new PageResult<>(dtos, dtos.size(), page, size, false), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:edit")
    @PostMapping("/referentials")
    public Result<ReferentialDto> createReferential(@RequestBody ReferentialDto dto) {
        Referential entity = new Referential();
        entity.setCategory(dto.category());
        entity.setCode(dto.code());
        entity.setValue(dto.value());
        entity.setLocale(dto.locale());
        entity.setSortOrder(dto.sortOrder());
        entity.setActive(dto.active());
        Referential saved = referentialRepository.save(entity);
        audit("REFERENTIAL", String.valueOf(saved.getId()), "CREATE", "SUCCESS");
        return Result.ok(toDto(saved), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:edit")
    @PutMapping("/referentials/{id}")
    public Result<ReferentialDto> updateReferential(@PathVariable Long id, @RequestBody ReferentialDto dto) {
        Referential entity = referentialRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.referential.notFound")));
        entity.setCategory(dto.category());
        entity.setCode(dto.code());
        entity.setValue(dto.value());
        entity.setLocale(dto.locale());
        entity.setSortOrder(dto.sortOrder());
        entity.setActive(dto.active());
        Referential saved = referentialRepository.save(entity);
        audit("REFERENTIAL", String.valueOf(saved.getId()), "UPDATE", "SUCCESS");
        recordConfigApproval("REFERENTIAL", String.valueOf(saved.getId()), "Updated referential: " + saved.getCategory() + "/" + saved.getCode());
        return Result.ok(toDto(saved), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:edit")
    @DeleteMapping("/referentials/{id}")
    public Result<Void> deleteReferential(@PathVariable Long id) {
        referentialRepository.deleteById(id);
        audit("REFERENTIAL", String.valueOf(id), "DELETE", "SUCCESS");
        recordConfigApproval("REFERENTIAL", String.valueOf(id), "Deleted referential #" + id);
        return Result.ok(TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:view")
    @GetMapping("/compliance-rules")
    public Result<PageResult<ComplianceRuleDto>> listComplianceRules(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        return Result.ok(paginate(complianceRuleRepository.findAll().stream().map(this::toDto).toList(), page, size), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:edit")
    @PostMapping("/compliance-rules")
    public Result<ComplianceRuleDto> createComplianceRule(@RequestBody ComplianceRuleDto dto) {
        ComplianceRule entity = new ComplianceRule();
        entity.setRuleType(dto.ruleType());
        entity.setName(dto.name());
        entity.setConditionExpr(dto.conditionExpr());
        entity.setAction(dto.action());
        entity.setActive(dto.active());
        entity.setGrayScale(dto.grayScale());
        ComplianceRule saved = complianceRuleRepository.save(entity);
        audit("COMPLIANCE_RULE", String.valueOf(saved.getId()), "CREATE", "SUCCESS");
        return Result.ok(toDto(saved), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:edit")
    @PutMapping("/compliance-rules/{id}")
    public Result<ComplianceRuleDto> updateComplianceRule(@PathVariable Long id, @RequestBody ComplianceRuleDto dto) {
        ComplianceRule entity = complianceRuleRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.complianceRule.notFound")));
        entity.setRuleType(dto.ruleType());
        entity.setName(dto.name());
        entity.setConditionExpr(dto.conditionExpr());
        entity.setAction(dto.action());
        entity.setActive(dto.active());
        entity.setGrayScale(dto.grayScale());
        ComplianceRule saved = complianceRuleRepository.save(entity);
        audit("COMPLIANCE_RULE", String.valueOf(saved.getId()), "UPDATE", "SUCCESS");
        recordConfigApproval("COMPLIANCE_RULE", String.valueOf(saved.getId()), "Updated compliance rule: " + saved.getName());
        return Result.ok(toDto(saved), TraceContext.getOrCreate());
    }

    @RequirePermission("sc:config:edit")
    @DeleteMapping("/compliance-rules/{id}")
    public Result<Void> deleteComplianceRule(@PathVariable Long id) {
        complianceRuleRepository.deleteById(id);
        audit("COMPLIANCE_RULE", String.valueOf(id), "DELETE", "SUCCESS");
        recordConfigApproval("COMPLIANCE_RULE", String.valueOf(id), "Deleted compliance rule #" + id);
        return Result.ok(TraceContext.getOrCreate());
    }

    // ========== Phase 3: Entity CRUD (JPA persisted) ==========

    @RequirePermission("oc:order:view")
    @GetMapping("/stores")
    public Result<PageResult<StoreDto>> listStores(
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "10") int size,
            @RequestParam(name = "country", required = false) String country) {
        List<Store> entities = country != null && !country.isEmpty()
                ? storeRepository.findByCountry(country)
                : storeRepository.findAll();
        List<StoreDto> dtos = entities.stream().map(this::toDto).toList();
        return Result.ok(new PageResult<>(dtos, dtos.size(), page, size, false), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:edit")
    @PostMapping("/stores")
    public Result<StoreDto> createStore(@RequestBody StoreDto dto) {
        Store entity = new Store();
        entity.setBoutiqueCode(dto.boutiqueCode());
        entity.setSemCode(dto.semCode());
        entity.setCrmCode(dto.crmCode());
        entity.setName(dto.name());
        entity.setCountry(dto.country());
        entity.setCity(dto.city());
        entity.setAddress(dto.address());
        entity.setPickup(dto.pickup());
        entity.setBsaod(dto.bsaod());
        entity.setServices(dto.services());
        entity.setAssortments(dto.assortments());
        entity.setGeoLat(dto.geoLat());
        entity.setGeoLng(dto.geoLng());
        entity.setLeadTime(dto.leadTime());
        entity.setActive(dto.active());
        Store saved = storeRepository.save(entity);
        audit("STORE", String.valueOf(saved.getId()), "CREATE", "SUCCESS");
        return Result.ok(toDto(saved), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:edit")
    @PutMapping("/stores/{id}")
    public Result<StoreDto> updateStore(@PathVariable Long id, @RequestBody StoreDto dto) {
        Store entity = storeRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.store.notFound")));
        entity.setBoutiqueCode(dto.boutiqueCode());
        entity.setSemCode(dto.semCode());
        entity.setCrmCode(dto.crmCode());
        entity.setName(dto.name());
        entity.setCountry(dto.country());
        entity.setCity(dto.city());
        entity.setAddress(dto.address());
        entity.setPickup(dto.pickup());
        entity.setBsaod(dto.bsaod());
        entity.setServices(dto.services());
        entity.setAssortments(dto.assortments());
        entity.setGeoLat(dto.geoLat());
        entity.setGeoLng(dto.geoLng());
        entity.setLeadTime(dto.leadTime());
        entity.setActive(dto.active());
        Store saved = storeRepository.save(entity);
        audit("STORE", String.valueOf(saved.getId()), "UPDATE", "SUCCESS");
        return Result.ok(toDto(saved), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:edit")
    @DeleteMapping("/stores/{id}")
    public Result<Void> deleteStore(@PathVariable Long id) {
        storeRepository.deleteById(id);
        audit("STORE", String.valueOf(id), "DELETE", "SUCCESS");
        return Result.ok(TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:view")
    @GetMapping("/campaigns")
    public Result<PageResult<CampaignDto>> listCampaigns(
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "10") int size) {
        List<CampaignDto> dtos = campaignRepository.findAll().stream().map(this::toDto).toList();
        return Result.ok(new PageResult<>(dtos, dtos.size(), page, size, false), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:edit")
    @PostMapping("/campaigns")
    public Result<CampaignDto> createCampaign(@RequestBody CampaignDto dto) {
        Campaign entity = new Campaign();
        entity.setCode(dto.code());
        entity.setName(dto.name());
        entity.setType(dto.type());
        entity.setValue(dto.value());
        entity.setStatus(dto.status());
        entity.setStartAt(dto.startAt());
        entity.setEndAt(dto.endAt());
        Campaign saved = campaignRepository.save(entity);
        audit("CAMPAIGN", String.valueOf(saved.getId()), "CREATE", "SUCCESS");
        return Result.ok(toDto(saved), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:edit")
    @PutMapping("/campaigns/{id}")
    public Result<CampaignDto> updateCampaign(@PathVariable Long id, @RequestBody CampaignDto dto) {
        Campaign entity = campaignRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.campaign.notFound")));
        entity.setCode(dto.code());
        entity.setName(dto.name());
        entity.setType(dto.type());
        entity.setValue(dto.value());
        entity.setStatus(dto.status());
        entity.setStartAt(dto.startAt());
        entity.setEndAt(dto.endAt());
        Campaign saved = campaignRepository.save(entity);
        audit("CAMPAIGN", String.valueOf(saved.getId()), "UPDATE", "SUCCESS");
        return Result.ok(toDto(saved), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:edit")
    @DeleteMapping("/campaigns/{id}")
    public Result<Void> deleteCampaign(@PathVariable Long id) {
        campaignRepository.deleteById(id);
        audit("CAMPAIGN", String.valueOf(id), "DELETE", "SUCCESS");
        return Result.ok(TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:view")
    @GetMapping("/products")
    public Result<PageResult<ProductDto>> listProducts(
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "10") int size) {
        List<ProductDto> dtos = productRepository.findAll().stream().map(this::toDto).toList();
        return Result.ok(new PageResult<>(dtos, dtos.size(), page, size, false), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:edit")
    @PostMapping("/products")
    public Result<ProductDto> createProduct(@RequestBody ProductDto dto) {
        Product entity = new Product();
        entity.setSku(dto.sku());
        entity.setName(dto.name());
        entity.setCategory(dto.category());
        entity.setPrice(dto.price());
        entity.setStatus(dto.status());
        Product saved = productRepository.save(entity);
        audit("PRODUCT", String.valueOf(saved.getId()), "CREATE", "SUCCESS");
        return Result.ok(toDto(saved), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:edit")
    @PutMapping("/products/{id}")
    public Result<ProductDto> updateProduct(@PathVariable Long id, @RequestBody ProductDto dto) {
        Product entity = productRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.product.notFound")));
        entity.setSku(dto.sku());
        entity.setName(dto.name());
        entity.setCategory(dto.category());
        entity.setPrice(dto.price());
        entity.setStatus(dto.status());
        Product saved = productRepository.save(entity);
        audit("PRODUCT", String.valueOf(saved.getId()), "UPDATE", "SUCCESS");
        return Result.ok(toDto(saved), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:order:edit")
    @DeleteMapping("/products/{id}")
    public Result<Void> deleteProduct(@PathVariable Long id) {
        productRepository.deleteById(id);
        audit("PRODUCT", String.valueOf(id), "DELETE", "SUCCESS");
        return Result.ok(TraceContext.getOrCreate());
    }

    @RequirePermission("oc:customer:view")
    @GetMapping("/customers")
    public Result<PageResult<CustomerDto>> listCustomers(
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "10") int size,
            @RequestParam(name = "q", required = false) String q) {
        List<Customer> entities = customerRepository.findAll();
        if (q != null && !q.isEmpty()) {
            String s = q.toLowerCase();
            entities = entities.stream().filter(c -> c.getName().toLowerCase().contains(s) || (c.getPhone() != null && c.getPhone().contains(s))).toList();
        }
        List<CustomerDto> dtos = entities.stream().map(this::toDto).toList();
        // ABAC: filter by store scope
        dtos = dataPermissionService.filterByStore(dtos, CustomerDto::storeCode);
        return Result.ok(new PageResult<>(dtos, dtos.size(), page, size, false), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:customer:edit")
    @PostMapping("/customers")
    public Result<CustomerDto> createCustomer(@RequestBody CustomerDto dto) {
        Customer entity = new Customer();
        entity.setCustomerNo(dto.customerNo());
        entity.setName(dto.name());
        entity.setPhone(dto.phone());
        entity.setEmail(dto.email());
        entity.setTier(dto.tier());
        entity.setStatus(dto.status());
        entity.setStoreCode(dto.storeCode());
        Customer saved = customerRepository.save(entity);
        audit("CUSTOMER", String.valueOf(saved.getId()), "CREATE", "SUCCESS");
        return Result.ok(toDto(saved), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:customer:edit")
    @PutMapping("/customers/{id}")
    public Result<CustomerDto> updateCustomer(@PathVariable Long id, @RequestBody CustomerDto dto) {
        Customer entity = customerRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, msg("error.customer.notFound")));
        entity.setCustomerNo(dto.customerNo());
        entity.setName(dto.name());
        entity.setPhone(dto.phone());
        entity.setEmail(dto.email());
        entity.setTier(dto.tier());
        entity.setStatus(dto.status());
        entity.setStoreCode(dto.storeCode());
        Customer saved = customerRepository.save(entity);
        audit("CUSTOMER", String.valueOf(saved.getId()), "UPDATE", "SUCCESS");
        return Result.ok(toDto(saved), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:customer:edit")
    @DeleteMapping("/customers/{id}")
    public Result<Void> deleteCustomer(@PathVariable Long id) {
        customerRepository.deleteById(id);
        audit("CUSTOMER", String.valueOf(id), "DELETE", "SUCCESS");
        return Result.ok(TraceContext.getOrCreate());
    }

    // Entity -> DTO converters
    private FeatureFlagDto toDto(FeatureFlag e) {
        return new FeatureFlagDto(e.getId(), e.getFlagKey(), e.getName(), e.isEnabled(),
                e.getGrayScalePercent() != null ? e.getGrayScalePercent() : 0, e.getWhiteList(), e.getDescription());
    }
    private ConfigEntryDto toDto(ConfigEntry e) {
        return new ConfigEntryDto(e.getId(), e.getConfigKey(), e.getConfigValue(), e.getScope(), e.getDescription(), e.getVersion());
    }
    private ReferentialDto toDto(Referential e) {
        return new ReferentialDto(e.getId(), e.getCategory(), e.getCode(), e.getValue(), e.getLocale(),
                e.getSortOrder() != null ? e.getSortOrder() : 0, e.isActive());
    }
    private ComplianceRuleDto toDto(ComplianceRule e) {
        return new ComplianceRuleDto(e.getId(), e.getRuleType(), e.getName(), e.getConditionExpr(), e.getAction(), e.isActive(), e.isGrayScale());
    }
    private StoreDto toDto(Store e) {
        return new StoreDto(e.getId(), e.getBoutiqueCode(), e.getSemCode(), e.getCrmCode(), e.getName(),
                e.getCountry(), e.getCity(), e.getAddress(), e.isPickup(), e.isBsaod(),
                e.getServices(), e.getAssortments(),
                e.getGeoLat() != null ? e.getGeoLat() : 0.0,
                e.getGeoLng() != null ? e.getGeoLng() : 0.0,
                e.getLeadTime() != null ? e.getLeadTime() : 0, e.isActive());
    }
    private CampaignDto toDto(Campaign e) {
        return new CampaignDto(e.getId(), e.getCode(), e.getName(), e.getType(), e.getValue(), e.getStatus(), e.getStartAt(), e.getEndAt());
    }
    private ProductDto toDto(Product e) {
        return new ProductDto(e.getId(), e.getSku(), e.getName(), e.getCategory(), e.getPrice(), e.getStatus());
    }
    private CustomerDto toDto(Customer e) {
        return new CustomerDto(e.getId(), e.getCustomerNo(), e.getName(), e.getPhone(), e.getEmail(), e.getTier(), e.getStatus(), e.getStoreCode());
    }

    private boolean hasAnyRole(String requiredRoles, List<String> userRoles) {
        if (userRoles != null && userRoles.contains("sys_admin")) return true;
        if (requiredRoles == null || requiredRoles.isEmpty()) return true;
        List<String> reqList = Arrays.asList(requiredRoles.split(","));
        return userRoles != null && userRoles.stream().anyMatch(reqList::contains);
    }

    private OrderDto toDto(OrderEntity e) {
        return new OrderDto(e.getId(), e.getOrderNo(), e.getStatus(), e.getCustomerId(),
                e.getTotalAmount() != null ? e.getTotalAmount() : BigDecimal.ZERO,
                e.getCurrency(), e.getChannel(),
                e.getCreatedAt() != null ? e.getCreatedAt().toString() : null);
    }

    private OrderDetailDto toDetailDto(OrderEntity e, List<OrderItemDto> items, List<OrderStatusHistoryDto> history) {
        return new OrderDetailDto(e.getId(), e.getOrderNo(), e.getStatus(), e.getCustomerId(),
                e.getTotalAmount() != null ? e.getTotalAmount() : BigDecimal.ZERO,
                e.getCurrency(), e.getChannel(),
                e.getCreatedAt() != null ? e.getCreatedAt().toString() : null,
                e.getCancelReason(), e.getRiskDecision(), e.getRiskReason(),
                items, history);
    }

    private PaymentDto toDto(Payment e) {
        return new PaymentDto(e.getId(), e.getPaymentNo(), e.getOrderNo(),
                e.getAmount() != null ? e.getAmount() : BigDecimal.ZERO,
                e.getCurrency(), e.getStatus(),
                e.getPaidAt() != null ? e.getPaidAt().toString() : null);
    }

    private PaymentDetailDto toDetailDto(Payment e, List<PaymentTransactionDto> transactions) {
        return new PaymentDetailDto(e.getId(), e.getPaymentNo(), e.getOrderNo(),
                e.getAmount() != null ? e.getAmount() : BigDecimal.ZERO,
                e.getCurrency(), e.getStatus(), e.getPaymentMethod(),
                e.getPaidAt() != null ? e.getPaidAt().toString() : null,
                e.getThirdPartyTxId(), transactions);
    }

    private ReservationDto toDto(Reservation e) {
        return new ReservationDto(e.getId(), e.getReservationNo(), e.getOrderNo(), e.getSku(),
                e.getQuantity(), e.getStatus(), e.getWarehouseCode(),
                e.getCreatedAt() != null ? e.getCreatedAt().toString() : null);
    }

    private InventoryDto toDto(Stock e) {
        return new InventoryDto(e.getId(), e.getSku(), e.getWarehouseCode(),
                e.getAvailableQty() != null ? e.getAvailableQty() : 0,
                e.getReservedQty() != null ? e.getReservedQty() : 0,
                e.getLockedQty() != null ? e.getLockedQty() : 0);
    }

    private WorkItemDto toDto(WorkItem e) {
        return new WorkItemDto(e.getId(), e.getWorkId(), e.getResourceType(), e.getResourceId(), e.getActionType(),
                e.getSlaDeadline() != null ? e.getSlaDeadline().toString() : null,
                e.getPriority(), e.getAssignee(), e.getLockHolder(),
                e.getLockExpiredAt() != null ? e.getLockExpiredAt().toString() : null,
                e.getStatus(), e.getRequiredRoles(), e.getTitle(), e.getDescription());
    }

    private ApprovalDto toDto(Approval e) {
        return new ApprovalDto(e.getId(), e.getApprovalNo(), e.getType(), e.getTargetType(), e.getTargetNo(),
                e.getRequester(), e.getApprover(), e.getStatus(),
                e.getRequestedAt() != null ? e.getRequestedAt().toString() : null,
                e.getApprovedAt() != null ? e.getApprovedAt().toString() : null,
                e.getComment());
    }

    private ApprovalHistoryDto toDto(ApprovalHistory e) {
        return new ApprovalHistoryDto(e.getId(), e.getApprovalId(), e.getFromStatus(), e.getToStatus(),
                e.getOperator(), e.getOperatorRole(), e.getComment(),
                e.getCreatedAt() != null ? e.getCreatedAt().toString() : null);
    }

    private CareTicketDto toDto(CareTicket e) {
        return new CareTicketDto(e.getId(), e.getTicketNo(), e.getOrderNo(), e.getCustomerId(), e.getType(),
                e.getStatus(), e.getPriority(), e.getSubject(), e.getDescription(), e.getAssignedTo(),
                e.getReturnReason(), e.getRefundStatus(),
                e.getCreatedAt() != null ? e.getCreatedAt().toString() : null,
                e.getUpdatedAt() != null ? e.getUpdatedAt().toString() : null);
    }

    private ReconciliationRecordDto toDto(ReconciliationRecord e) {
        return new ReconciliationRecordDto(e.getId(), e.getReconciliationNo(), e.getChannel(), e.getAdapterVendor(), e.getOrderNo(), e.getPaymentNo(),
                e.getPlatformAmount(), e.getChannelAmount(), e.getDiffAmount(), e.getStatus(),
                e.getConfirmedBy(), e.getConfirmedAt() != null ? e.getConfirmedAt().toString() : null,
                e.getAdjustedBy(), e.getAdjustedAt() != null ? e.getAdjustedAt().toString() : null,
                e.getClosedBy(), e.getClosedAt() != null ? e.getClosedAt().toString() : null,
                e.getRemark(),
                e.getCreatedAt() != null ? e.getCreatedAt().toString() : null,
                e.getUpdatedAt() != null ? e.getUpdatedAt().toString() : null);
    }

    private SagaInstanceDto toDto(SagaInstance e) {
        return new SagaInstanceDto(e.getId(), e.getSagaType(), e.getSagaName(), e.getOrderNo(), e.getStatus(),
                e.getCurrentStep(), e.getCurrentStepIndex(),
                e.getStartedAt() != null ? e.getStartedAt().toString() : null,
                e.getCompletedAt() != null ? e.getCompletedAt().toString() : null,
                e.getErrorMessage(),
                e.getCreatedAt() != null ? e.getCreatedAt().toString() : null);
    }

    private SagaStepLogDto toDto(SagaStepLog e) {
        return new SagaStepLogDto(e.getId(), e.getSagaInstanceId(), e.getStepName(), e.getStepType(), e.getStatus(),
                e.getInputData(), e.getOutputData(), e.getErrorMessage(), e.getSequence(),
                e.getStartedAt() != null ? e.getStartedAt().toString() : null,
                e.getCompletedAt() != null ? e.getCompletedAt().toString() : null);
    }

    public record OrderDto(Long id, String orderNo, String status, Long customerId, BigDecimal totalAmount, String currency, String channel, String createdAt) {}
    public record OrderItemDto(Long id, String sku, String name, Integer quantity, BigDecimal unitPrice, BigDecimal lineTotal, String currency) {}
    public record OrderStatusHistoryDto(Long id, String fromStatus, String toStatus, String changedBy, String reason, String createdAt) {}
    public record OrderDetailDto(Long id, String orderNo, String status, Long customerId, BigDecimal totalAmount, String currency, String channel, String createdAt,
                                  String cancelReason, String riskDecision, String riskReason,
                                  List<OrderItemDto> items, List<OrderStatusHistoryDto> history) {}
    public record PaymentDto(Long id, String paymentNo, String orderNo, BigDecimal amount, String currency, String status, String paidAt) {}
    public record PaymentTransactionDto(Long id, String txNo, String type, String status, BigDecimal amount, String currency, String gatewayResponse, String createdAt) {}
    public record PaymentDetailDto(Long id, String paymentNo, String orderNo, BigDecimal amount, String currency, String status, String paymentMethod, String paidAt, String thirdPartyTxId, List<PaymentTransactionDto> transactions) {}
    public record InventoryDto(Long id, String sku, String warehouseCode, Integer availableQty, Integer reservedQty, Integer lockedQty) {}
    public record ReservationDto(Long id, String reservationNo, String orderNo, String sku, Integer quantity, String status, String warehouseCode, String createdAt) {}
    public record WorkItemDto(Long id, String workId, String resourceType, String resourceId, String actionType,
                              String slaDeadline, String priority, String assignee, String lockHolder,
                              String lockExpiredAt, String status, String requiredRoles, String title, String description) {}
    public record ApprovalDto(Long id, String approvalNo, String type, String targetType, String targetNo, String requester, String approver, String status, String requestedAt, String approvedAt, String comment) {}
    public record ApprovalHistoryDto(Long id, Long approvalId, String fromStatus, String toStatus, String operator, String operatorRole, String comment, String createdAt) {}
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

    private SagaDefinitionDto toSagaDefinitionDto(SagaDefinition e) {
        return new SagaDefinitionDto(e.getId(), e.getSagaType(), e.getSagaName(), e.getDescription(),
                e.getVersion(), e.getActive(),
                e.getCreatedAt() != null ? e.getCreatedAt().toString() : null,
                e.getUpdatedAt() != null ? e.getUpdatedAt().toString() : null);
    }

    private SagaDefinitionDetailDto toSagaDefinitionDetailDto(SagaDefinition e) {
        return new SagaDefinitionDetailDto(e.getId(), e.getSagaType(), e.getSagaName(), e.getYamlContent(),
                e.getTriggerEvents(), e.getKeyField(), e.getDescription(), e.getVersion(), e.getActive(),
                e.getCreatedAt() != null ? e.getCreatedAt().toString() : null,
                e.getUpdatedAt() != null ? e.getUpdatedAt().toString() : null);
    }

    // Phase 1 DTOs
    public record FeatureFlagDto(Long id, String flagKey, String name, boolean enabled, int grayScalePercent, String whiteList, String description) {}
    public record ConfigEntryDto(Long id, String configKey, String configValue, String scope, String description, int version) {}
    public record ReferentialDto(Long id, String category, String code, String value, String locale, int sortOrder, boolean active) {}
    public record ComplianceRuleDto(Long id, String ruleType, String name, String conditionExpr, String action, boolean active, boolean grayScale) {}

    // Phase 3 DTOs
    public record StoreDto(Long id, String boutiqueCode, String semCode, String crmCode, String name, String country, String city, String address, boolean pickup, boolean bsaod, String services, String assortments, double geoLat, double geoLng, int leadTime, boolean active) {}
    public record CampaignDto(Long id, String code, String name, String type, int value, String status, String startAt, String endAt) {}
    public record ProductDto(Long id, String sku, String name, String category, int price, String status) {}
    public record CustomerDto(Long id, String customerNo, String name, String phone, String email, String tier, String status, String storeCode) {}

    private List<FeatureFlagDto> getMockFeatureFlags() {
        return List.of(
                new FeatureFlagDto(1L, "new-checkout-flow", "New Checkout Flow", true, 10, "CUST001,CUST002", "Redesigned checkout experience"),
                new FeatureFlagDto(2L, "express-delivery", "Express Delivery", false, 0, "", "Same-day delivery option")
        );
    }

    private List<ConfigEntryDto> getMockConfigEntries() {
        return List.of(
                new ConfigEntryDto(1L, "order.timeout.minutes", "30", "GLOBAL", "Order auto-cancel timeout", 1),
                new ConfigEntryDto(2L, "inventory.sync.interval", "300", "CN", "Inventory sync interval seconds", 2)
        );
    }

    private List<ReferentialDto> getMockReferentials() {
        return List.of(
                new ReferentialDto(1L, "COUNTRY", "CN", "China", "en", 1, true),
                new ReferentialDto(2L, "COUNTRY", "US", "United States", "en", 2, true),
                new ReferentialDto(3L, "ORDER_STATUS", "PENDING", "Pending", "en", 1, true),
                new ReferentialDto(4L, "ORDER_STATUS", "PAID", "Paid", "en", 2, true)
        );
    }

    private List<ComplianceRuleDto> getMockComplianceRules() {
        return List.of(
                new ComplianceRuleDto(1L, "AGE_RESTRICTION", "Age Restriction Check", "customer.age < 18", "BLOCK", true, false),
                new ComplianceRuleDto(2L, "FRAUD_CHECK", "High Value Fraud Detection", "order.amount > 50000 AND customer.tier == \"NEW\"", "REVIEW", true, true)
        );
    }

    private List<StoreDto> getMockStores() {
        return List.of(
                new StoreDto(1L, "BJ001", "SEM_BJ_001", "CRM_BJ_001", "Beijing SKP", "CN", "Beijing", "No.1 SKP Rd", true, true, "REPAIR,ALTERATION", "WATCH,BAG", 39.9, 116.4, 2, true),
                new StoreDto(2L, "SH001", "SEM_SH_001", "CRM_SH_001", "Shanghai Plaza 66", "CN", "Shanghai", "No.66 Nanjing Rd", true, false, "REPAIR", "WATCH,Jewelry", 31.2, 121.4, 3, true)
        );
    }

    private List<CampaignDto> getMockCampaigns() {
        return List.of(
                new CampaignDto(1L, "SUMMER2024", "Summer Sale", "percentage", 20, "ACTIVE", "2024-06-01", "2024-08-31"),
                new CampaignDto(2L, "VIP10", "VIP Exclusive", "fixed", 1000, "ACTIVE", "2024-01-01", "2024-12-31"),
                new CampaignDto(3L, "NEWUSER", "New User Gift", "fixed", 500, "EXPIRED", "2024-01-01", "2024-03-31")
        );
    }

    private List<ProductDto> getMockProducts() {
        return List.of(
                new ProductDto(1L, "SKU001", "Luxury Watch A", "Watches", 29999, "ACTIVE"),
                new ProductDto(2L, "SKU002", "Leather Bag B", "Bags", 15999, "ACTIVE"),
                new ProductDto(3L, "SKU003", "Silk Scarf C", "Accessories", 3999, "ACTIVE"),
                new ProductDto(4L, "SKU004", "Gold Ring D", "Jewelry", 8999, "OUT_OF_STOCK")
        );
    }

    private List<CustomerDto> getMockCustomers() {
        return List.of(
                new CustomerDto(1L, "CUST000001", "Zhang ***", "138****8888", "z***@example.com", "VIP", "ACTIVE", "BJ001"),
                new CustomerDto(2L, "CUST000002", "Li ***", "139****9999", "l***@example.com", "STANDARD", "ACTIVE", "SH001"),
                new CustomerDto(3L, "CUST000003", "Wang ***", "137****7777", "w***@example.com", "GOLD", "ACTIVE", "BJ001"),
                new CustomerDto(4L, "CUST000004", "Chen ***", "136****6666", "c***@example.com", "STANDARD", "INACTIVE", "SH001")
        );
    }
}
