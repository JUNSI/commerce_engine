package com.deepcommerce.order.adapter.web;

import com.deepcommerce.order.application.service.OrderService;
import com.deepcommerce.order.domain.entity.Order;
import com.deepcommerce.order.domain.entity.OrderItem;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.trace.TraceContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@Tag(name = "Order Service", description = "订单域北向契约（含 draft/审批/风控/退货/补发）")
@RestController
@RequestMapping("/api/v1/orders")
@RequiredArgsConstructor
public class OrderController {
    private final OrderService orderService;

    @Operation(
        summary = "创建订单（含 draft 标记）",
        description = "【幂等创建】通过 Idempotency-Key 实现精确一次创建。流程：1) 幂等性检查 → 2) 生成 16 位订单号 → 3) 初始化 DRAFT 状态 → 4) 持久化订单及行项 → 5) 记录幂等凭证 → 6) 同步 ES → 7) 发布 order.created 事件（Outbox）。下游：库存服务预留、风控异步评估。异常：DB 冲突自动回滚，ES 失败异步补偿。"
    )
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Result<Order> createOrder(
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @RequestHeader("X-Channel") String channel,
            @RequestBody Map<String, Object> request) {
        Long customerId = Long.valueOf(request.get("customerId").toString());
        BigDecimal amount = new BigDecimal(request.get("amount").toString());
        String currency = (String) request.get("currency");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> itemMaps = (List<Map<String, Object>>) request.get("items");
        List<OrderItem> items = itemMaps == null ? null : itemMaps.stream().map(m -> {
            OrderItem i = new OrderItem();
            i.setLineId((String) m.getOrDefault("lineId", "line-" + System.currentTimeMillis()));
            i.setSkuId((String) m.get("sku"));
            i.setSkuNameSnapshot((String) m.get("productName"));
            i.setQty((Integer) m.get("quantity"));
            i.setPriceSnapshot(new BigDecimal(m.get("unitPrice").toString()));
            i.setLineTotal(new BigDecimal(m.get("totalPrice").toString()));
            i.setCurrency((String) m.get("currency"));
            return i;
        }).toList();
        Order order = orderService.createOrder(customerId, amount, currency, items, channel, idempotencyKey);
        return Result.ok(order, TraceContext.getOrCreate());
    }

    @Operation(summary = "查询订单详情", description = "【只读查询】通过主键 ID 查询订单聚合根，自动加载关联 OrderItem 列表。JPA findById 直接查库，未找到抛出 404。")
    @GetMapping("/{id}")
    public Result<Order> getOrder(@PathVariable Long id) {
        Order order = orderService.getOrder(id);
        return Result.ok(order, TraceContext.getOrCreate());
    }

    @Operation(summary = "订单列表分页查询", description = "【只读查询】支持按状态过滤的分页查询。JPA Pageable 按 id 倒序，status 非空时走索引查询。默认 page=0, size=10。")
    @GetMapping
    public Result<Page<Order>> listOrders(
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "10") int size,
            @RequestParam(name = "status", required = false) String status) {
        Pageable pageable = PageRequest.of(page, size, Sort.by("id").descending());
        Page<Order> orders = orderService.listOrders(pageable, status);
        return Result.ok(orders, TraceContext.getOrCreate());
    }

    @Operation(
        summary = "确认草稿订单（DRAFT→CONFIRMED）",
        description = "【状态机驱动】订单确认核心入口。流程：1) 加载订单 → 2) 风控服务实时评估（gRPC）→ 3) 风控 REJECT 则自动取消（422）→ 4) 状态机校验 DRAFT→CONFIRMED → 5) 清除 draft 标记 → 6) 同步 ES → 7) 发布 order.confirmed。下游：库存预留转扣减、OMS 配货、通知短信。异常：风控超时降级（默认通过）；终态不可确认（409）。"
    )
    @PostMapping("/{id}/confirm")
    public Result<Order> confirmOrder(@PathVariable Long id) {
        Order order = orderService.confirmOrder(id);
        return Result.ok(order, TraceContext.getOrCreate());
    }

    @Operation(
        summary = "取消订单",
        description = "【状态机驱动 + 补偿触发】取消入口。流程：1) 加载订单 → 2) 校验非终态 → 3) 状态机流转至 CANCELLED → 4) 发布 order.cancelled。下游：库存释放、支付退款（若已付）、OMS 取消配货。异常：终态订单不可取消（409）。补偿：已支付自动退款，已配货回传取消。"
    )
    @PostMapping("/{id}/cancel")
    public Result<Order> cancelOrder(@PathVariable Long id, @RequestBody Map<String, String> request) {
        String reason = request.getOrDefault("reason", "Customer request");
        Order order = orderService.cancelOrder(id, reason);
        return Result.ok(order, TraceContext.getOrCreate());
    }

    @Operation(
        summary = "订单支付完成（PENDING_PAYMENT/RISK_REVIEW→PAID）",
        description = "【支付回调驱动】支付服务或 Saga 编排器收到 PSP 回调后调用。流程：1) 加载订单 → 2) 状态机校验仅 PENDING_PAYMENT 或 RISK_REVIEW 可转 PAID → 3) 流转至 PAID → 4) 同步 ES → 5) 发布 order.paid。下游：库存转扣减、OMS 配货、发票异步开票。异常：非预期状态返回 409。补偿：支付回调幂等。"
    )
    @PostMapping("/{id}/pay")
    public Result<Order> payOrder(@PathVariable Long id) {
        Order order = orderService.onPaymentCompleted(id);
        return Result.ok(order, TraceContext.getOrCreate());
    }

    @Operation(
        summary = "风控复核决策",
        description = "【人工风控决策】风控专员对订单复核。manualReview→RISK_REVIEW（暂停流转）；manualAccept→释放风控继续流转；manualReject→直接取消。流程：1) 加载订单 → 2) 记录决策 → 3) 状态流转 → 4) 发布对应事件。下游：Saga 监听恢复暂停实例。异常：重复决策幂等。补偿：RISK_REVIEW 超 24h 自动释放。"
    )
    @PostMapping("/{id}/risk-decision")
    public Result<Order> riskDecision(@PathVariable Long id, @RequestBody Map<String, String> request) {
        String decision = request.get("decision");
        String reason = request.get("reason");
        Order order = orderService.setRiskDecision(id, decision, reason);
        return Result.ok(order, TraceContext.getOrCreate());
    }

    @Operation(
        summary = "ECOM 经理审批决策",
        description = "【审批流】ECOM Manager 对大额/特殊渠道订单审批。流程：1) 加载订单 → 2) 防重复决策 → 3) 记录决策 → 4) Rejected 则自动取消并释放库存/预授权。下游：Saga 继续后续步骤。异常：重复决策 409。补偿：Rejected 自动触发取消。"
    )
    @PostMapping("/{id}/ecom-decision")
    public Result<Order> ecomDecision(@PathVariable Long id, @RequestBody Map<String, String> request) {
        String decision = request.get("decision");
        String comment = request.get("comment");
        Order order = orderService.ecomDecision(id, decision, comment);
        return Result.ok(order, TraceContext.getOrCreate());
    }

    @Operation(
        summary = "订单原子动作（非金额类）",
        description = "【批量原子操作】执行非金额类原子操作（setComment/blockPicking/unblockPicking/setCustomField）。金额类变更禁止通过此接口，须走 staged-edit。流程：逐条执行后统一持久化。下游：blockPicking 由 OMS 轮询感知。异常：未知 action 仅 warn 不中断；失败全回滚。"
    )
    @PostMapping("/{id}/actions")
    public Result<Order> applyActions(@PathVariable Long id, @RequestBody Map<String, Object> request) {
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> actions = (List<Map<String, Object>>) request.get("actions");
        Order order = orderService.applyActions(id, actions);
        return Result.ok(order, TraceContext.getOrCreate());
    }

    @Operation(
        summary = "拦截订单（Hold）",
        description = "【运营拦截】手动设置 blockPicking=true，阻止订单进入履约流程。OMS 配货阶段跳过被拦截订单。解除：调用 release-hold。"
    )
    @PostMapping("/{id}/hold")
    public Result<Order> holdOrder(@PathVariable Long id, @RequestBody Map<String, String> request) {
        String reason = request.getOrDefault("reason", "Manual hold");
        Order order = orderService.holdOrder(id, reason);
        return Result.ok(order, TraceContext.getOrCreate());
    }

    @Operation(
        summary = "解除订单拦截",
        description = "【解除拦截】清除 blockPicking 标记，恢复订单正常履约流程。OMS 下一轮轮询纳入配货范围。"
    )
    @PostMapping("/{id}/release-hold")
    public Result<Order> releaseHold(@PathVariable Long id) {
        Order order = orderService.releaseHold(id);
        return Result.ok(order, TraceContext.getOrCreate());
    }

    @Operation(
        summary = "OMS 已配货",
        description = "【履约推进】OMS 完成配货后调用，状态 PAID→ALLOCATED。下游：物流取件。"
    )
    @PostMapping("/{id}/allocated")
    public Result<Order> onOmsAllocated(@PathVariable Long id) {
        Order order = orderService.onOmsAllocated(id);
        return Result.ok(order, TraceContext.getOrCreate());
    }

    @Operation(
        summary = "物流已发货",
        description = "【履约推进】物流揽件后调用，状态 ALLOCATED/HANDOFF→SHIPPED。参数：trackingNo 快递单号。"
    )
    @PostMapping("/{id}/shipped")
    public Result<Order> onLogisticsShipped(@PathVariable Long id, @RequestBody Map<String, String> request) {
        String trackingNo = request.getOrDefault("trackingNo", "UNKNOWN");
        Order order = orderService.onLogisticsShipped(id, trackingNo);
        return Result.ok(order, TraceContext.getOrCreate());
    }

    @Operation(
        summary = "物流已送达",
        description = "【履约推进】快递签收后调用，状态 SHIPPED→DELIVERED。下游：客户确认收货倒计时启动。"
    )
    @PostMapping("/{id}/delivered")
    public Result<Order> onLogisticsDelivered(@PathVariable Long id) {
        Order order = orderService.onLogisticsDelivered(id);
        return Result.ok(order, TraceContext.getOrCreate());
    }

    @Operation(
        summary = "订单已完成",
        description = "【履约终态】客户确认收货或自动确认后调用，状态 DELIVERED→COMPLETED。终端状态，不可再正向流转。"
    )
    @PostMapping("/{id}/completed")
    public Result<Order> onOrderCompleted(@PathVariable Long id) {
        Order order = orderService.onOrderCompleted(id);
        return Result.ok(order, TraceContext.getOrCreate());
    }

    @Operation(
        summary = "创建退货单",
        description = "【售后入口】对已交付/完成订单发起退货。流程：1) 加载原订单 → 2) 状态机流转至 RETURNING → 3) 生成退货单号 → 4) 持久化。下游：OMS 创建退货指令；库存入库后释放。异常：非 DELIVERED/COMPLETED 不可退货（409）。补偿：audit rejected 回退 COMPLETED。"
    )
    @PostMapping("/{id}/returns")
    public Result<Order> createReturn(@PathVariable Long id, @RequestBody Map<String, Object> request) {
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) request.get("items");
        Order order = orderService.createReturn(id, items);
        return Result.ok(order, TraceContext.getOrCreate());
    }

    @Operation(
        summary = "退货审核",
        description = "【售后审批】approved→RETURNED 触发退款 Saga；rejected→COMPLETED 关闭退货。下游：支付原路退款；库存入库确认后释放。异常：非 RETURNING 不可审核（409）。"
    )
    @PostMapping("/returns/{id}/audit")
    public Result<Order> auditReturn(@PathVariable Long id, @RequestBody Map<String, String> request) {
        String decision = request.get("decision");
        Order order = orderService.auditReturn(id, decision);
        return Result.ok(order, TraceContext.getOrCreate());
    }

    @Operation(
        summary = "重置退货",
        description = "【售后撤销】撤销退货流程，清除退货单号，状态回退至 COMPLETED。用于退货审核前客户取消场景。下游：OMS 取消退货指令。"
    )
    @PostMapping("/returns/{id}/reset")
    public Result<Order> resetReturn(@PathVariable Long id) {
        Order order = orderService.resetReturn(id);
        return Result.ok(order, TraceContext.getOrCreate());
    }

    @Operation(
        summary = "补发资格查询",
        description = "【售后查询】检查订单是否满足补发条件。仅 DELIVERED/COMPLETED 可补发。返回 eligible 布尔值及原因。"
    )
    @GetMapping("/{id}/replacement/eligible")
    public Result<Map<String, Object>> checkReplacementEligible(@PathVariable Long id) {
        Map<String, Object> result = orderService.checkReplacementEligible(id);
        return Result.ok(result, TraceContext.getOrCreate());
    }

    @Operation(
        summary = "创建补发单",
        description = "【售后补救】为已交付订单创建补发子订单（状态 DRAFT，来源 replacement，关联原订单号）。需人工审核后确认发货。下游：OMS 处理配货发货。"
    )
    @PostMapping("/{id}/replacement")
    public Result<Order> createReplacement(@PathVariable Long id, @RequestBody Map<String, Object> request) {
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) request.get("items");
        Order order = orderService.createReplacement(id, items);
        return Result.ok(order, TraceContext.getOrCreate());
    }

    @Operation(
        summary = "草稿订单分阶段编辑",
        description = "【增量编辑】仅 DRAFT 状态订单可编辑。支持 setDeliveryDate/setComment。金额类编辑须走独立审批流。异常：非草稿返回 409。"
    )
    @PostMapping("/{id}/staged-edit")
    public Result<Order> stagedEdit(@PathVariable Long id, @RequestBody Map<String, Object> request) {
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> edits = (List<Map<String, Object>>) request.get("edits");
        Order order = orderService.stagedEdit(id, edits);
        return Result.ok(order, TraceContext.getOrCreate());
    }

    @Operation(
        summary = "创建补发/重发单（漏发场景）",
        description = "【漏发补救】针对 DELIVERED/COMPLETED 订单的漏发商品创建重发单（单号前缀 RSH，状态 DRAFT，来源 reship）。下游：OMS 处理配货。异常：非交付/完成状态返回 409。"
    )
    @PostMapping("/{id}/reship")
    public Result<Order> createReship(@PathVariable Long id, @RequestBody Map<String, Object> request) {
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) request.get("items");
        String reason = (String) request.getOrDefault("reason", "Missing item");
        Order order = orderService.createReship(id, items, reason);
        return Result.ok(order, TraceContext.getOrCreate());
    }
}
