package com.deepcommerce.payment.adapter.web;

import com.deepcommerce.payment.application.service.PaymentService;
import com.deepcommerce.payment.domain.entity.Payment;
import com.deepcommerce.payment.domain.entity.Refund;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/payments")
@RequiredArgsConstructor
public class PaymentController {
    private final PaymentService service;

    @Value("${ce.payment.internal.token:}")
    private String internalToken;

    @Value("${ce.payment.intent.require-binding:false}")
    private boolean requireIntentBinding;

    @RequirePermission("oc:payment:view")
    @GetMapping("/{id}")
    public Result<Payment> get(@PathVariable Long id) {
        Payment payment = service.findById(id);
        return Result.ok(payment, TraceContext.getOrCreate());
    }

    @RequirePermission("oc:payment:view")
    @GetMapping
    public Result<Page<Payment>> list(
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "10") int size,
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "search", required = false) String search) {
        Pageable pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 200), Sort.by("id").descending());
        Page<Payment> payments = service.listPayments(pageable, status, search);
        return Result.ok(payments, TraceContext.getOrCreate());
    }

    @RequirePermission("oc:payment:handle")
    @PostMapping
    public Result<Payment> create(@RequestBody CreatePaymentRequest request,
                                  @RequestHeader(value = "X-CE-Internal-Token", required = false) String providedToken) {
        if (requireIntentBinding && !internalTokenValid(providedToken)) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Direct payment creation is disabled; create a payment intent bound to a quote or order");
        }
        Payment payment = service.createPayment(request.orderNo(), request.amount(), request.currency(), request.paymentMethod());
        return Result.ok(payment, TraceContext.getOrCreate());
    }

    private boolean internalTokenValid(String providedToken) {
        return internalToken != null && !internalToken.isBlank()
            && providedToken != null && !providedToken.isBlank()
            && MessageDigest.isEqual(internalToken.getBytes(StandardCharsets.UTF_8),
                providedToken.getBytes(StandardCharsets.UTF_8));
    }

    @RequirePermission("oc:payment:handle")
    @PostMapping("/{provider}/initiate")
    public Result<Map<String, Object>> initiate(@PathVariable String provider, @RequestBody InitiateRequest request) {
        Map<String, Object> params = service.initiatePayment(request.paymentId(), provider);
        return Result.ok(params, TraceContext.getOrCreate());
    }

    @PostMapping("/{provider}/callback")
    public Result<String> callback(@PathVariable String provider,
                                   @RequestBody String payload,
                                   @RequestHeader Map<String, String> headers) {
        service.callback(provider, payload, headers);
        return Result.ok("accepted", TraceContext.getOrCreate());
    }

    @RequirePermission("oc:payment:handle")
    @PostMapping("/{id}/pay")
    public Result<Payment> markPaid(@PathVariable Long id,
                                    @RequestHeader(value = "X-CE-Internal-Token", required = false) String providedToken,
                                    @RequestBody MarkPaidRequest request) {
        if (internalToken == null || internalToken.isBlank() || providedToken == null || providedToken.isBlank()
                || !MessageDigest.isEqual(
                    internalToken.getBytes(StandardCharsets.UTF_8),
                    providedToken.getBytes(StandardCharsets.UTF_8))) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Internal payment authorization is required");
        }
        Payment payment = service.markPaid(id, request.thirdPartyTxId());
        return Result.ok(payment, TraceContext.getOrCreate());
    }

    @RequirePermission("oc:payment:handle")
    @PostMapping("/{id}/close")
    public Result<Payment> close(@PathVariable Long id) {
        Payment payment = service.closePayment(id);
        return Result.ok(payment, TraceContext.getOrCreate());
    }

    @RequirePermission("oc:payment:refund")
    @PostMapping("/{id}/refund")
    public Result<Refund> refund(@PathVariable Long id, @RequestBody RefundRequest request) {
        Refund refund = service.refund(id, request.amount(), request.reason());
        return Result.ok(refund, TraceContext.getOrCreate());
    }

    @RequirePermission("oc:payment:handle")
    @PostMapping("/{id}/extend")
    public Result<Payment> extend(@PathVariable Long id, @RequestBody ExtendRequest request) {
        Payment payment = service.extendExpiry(id, request.hours());
        return Result.ok(payment, TraceContext.getOrCreate());
    }

    @RequirePermission("oc:payment:view")
    @GetMapping("/batch")
    public Result<List<Payment>> listByOrderNos(@RequestParam("orderNos") List<String> orderNos) {
        return Result.ok(service.findByOrderNos(orderNos), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:payment:view")
    @GetMapping("/{provider}/installments")
    public Result<Map<String, Object>> installments(@PathVariable String provider,
                                                     @RequestParam Long paymentId) {
        Map<String, Object> plans = service.queryInstallmentPlans(paymentId, provider);
        return Result.ok(plans, TraceContext.getOrCreate());
    }

    @RequirePermission("oc:payment:handle")
    @PostMapping("/installment/create")
    public Result<Payment> createInstallment(@RequestBody InstallmentRequest request) {
        Payment payment = service.createInstallmentPayment(
                request.orderNo(), request.amount(), request.currency(),
                request.channel(), request.periods(), request.plan());
        return Result.ok(payment, TraceContext.getOrCreate());
    }

    @RequirePermission("oc:payment:handle")
    @PostMapping("/pay-by-link/generate")
    public Result<Map<String, Object>> generatePbl(@RequestBody PblRequest request) {
        Map<String, Object> result = service.generatePbl(request.paymentId(), request.channel());
        return Result.ok(result, TraceContext.getOrCreate());
    }

    @RequirePermission("oc:payment:handle")
    @PostMapping("/pay-by-link/cancel")
    public Result<Payment> cancelPbl(@RequestBody PblCancelRequest request) {
        Payment payment = service.cancelPbl(request.paymentId());
        return Result.ok(payment, TraceContext.getOrCreate());
    }

    @RequirePermission("oc:payment:handle")
    @PostMapping("/split/create")
    public Result<Payment> createSplit(@RequestBody SplitRequest request) {
        Payment payment = service.createSplitPayment(
                request.parentId(), request.orderNo(), request.amount(),
                request.currency(), request.paymentMethod(), request.channel());
        return Result.ok(payment, TraceContext.getOrCreate());
    }

    @RequirePermission("oc:payment:view")
    @GetMapping("/split/{parentId}")
    public Result<List<Payment>> getSplitPayments(@PathVariable Long parentId) {
        return Result.ok(service.findSplitPayments(parentId), TraceContext.getOrCreate());
    }

    @RequirePermission("oc:payment:view")
    @GetMapping("/order/{orderNo}")
    public Result<List<Payment>> findByOrderNo(@PathVariable String orderNo) {
        return Result.ok(service.findByOrderNo(orderNo), TraceContext.getOrCreate());
    }

    public record CreatePaymentRequest(String orderNo, BigDecimal amount, String currency, String paymentMethod) {}
    public record InitiateRequest(Long paymentId) {}
    public record MarkPaidRequest(String thirdPartyTxId) {}
    public record RefundRequest(BigDecimal amount, String reason) {}
    public record ExtendRequest(Integer hours) {}
    public record InstallmentRequest(String orderNo, BigDecimal amount, String currency, String channel, Integer periods, String plan) {}
    public record PblRequest(Long paymentId, String channel) {}
    public record PblCancelRequest(Long paymentId) {}
    public record SplitRequest(Long parentId, String orderNo, BigDecimal amount, String currency, String paymentMethod, String channel) {}
}
