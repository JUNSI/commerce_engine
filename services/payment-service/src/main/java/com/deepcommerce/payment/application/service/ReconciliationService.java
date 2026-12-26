package com.deepcommerce.payment.application.service;

import com.deepcommerce.payment.domain.entity.PaymentIntent;
import com.deepcommerce.payment.domain.entity.PaymentRefund;
import com.deepcommerce.payment.domain.entity.ReconciliationRecord;
import com.deepcommerce.payment.domain.repository.PaymentIntentRepository;
import com.deepcommerce.payment.domain.repository.PaymentRefundRepository;
import com.deepcommerce.payment.domain.repository.ReconciliationRecordRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Payment Runtime reconciliation against imported external channel statement rows.
 *
 * <p>Platform facts always come from Payment Runtime payment intents and refund records.
 * When no matching internal fact exists, a statement row is recorded as UNMATCHED rather
 * than fabricating a MATCHED result. Import requires {@code ce.reconciliation.enabled=true}.</p>
 */
@Service
@RequiredArgsConstructor
public class ReconciliationService {

    @Data
    public static class StatementRequest {
        private String statementRef;
        private String providerReference;
        private String channel;
        private String orderNo;
        private String paymentNo;
        private String refundNo;
        private String rmaNo;
        private BigDecimal amount;
        private String currency;
        private String occurredAt;
        private String remark;
        private String idempotencyKey;
    }

    private final ReconciliationRecordRepository recordRepository;
    private final PaymentIntentRepository intentRepository;
    private final PaymentRefundRepository refundRepository;

    @Value("${ce.reconciliation.enabled:false}")
    private boolean reconciliationEnabled;

    @Transactional
    public Map<String, Object> importStatement(StatementRequest request, String headerIdempotencyKey) {
        TransactionScope scope = TransactionScopeContext.require();
        requireNonGroupTenant(scope);
        if (!reconciliationEnabled) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Runtime reconciliation statement import is disabled in this environment (ce.reconciliation.enabled=false)");
        }
        if (request == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Statement row is required");
        }
        String channel = lower(request.getChannel());
        if (channel == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Statement channel is required");
        }
        BigDecimal channelAmount = request.getAmount();
        if (channelAmount == null) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Statement amount is required");
        }
        channelAmount = channelAmount.setScale(2, RoundingMode.HALF_UP);
        String statementRef = firstNonBlank(request.getStatementRef(), request.getProviderReference());
        if (statementRef == null) {
            String key = firstNonBlank(request.getIdempotencyKey(), headerIdempotencyKey);
            statementRef = key != null ? key : "STMT-" + UUID.randomUUID().toString().replace("-", "")
                .substring(0, 16).toUpperCase(Locale.ROOT);
        }
        String statementKey = statementRef.length() > 120 ? statementRef.substring(0, 120) : statementRef;
        ReconciliationRecord existing = recordRepository
            .findByTenantIdAndChannelAndStatementRef(scope.getTenantId(), channel, statementKey).orElse(null);
        if (existing != null) {
            if (existing.getChannelAmount() != null && existing.getChannelAmount().compareTo(channelAmount) == 0) {
                return toView(existing);
            }
            throw new DcException(DcErrorCode.CONFLICT,
                "Statement reference already imported with a different amount: " + statementKey);
        }

        Fact fact = resolveFact(scope, request);
        BigDecimal platformAmount = fact != null && fact.amount() != null ? fact.amount() : BigDecimal.ZERO;
        BigDecimal diffAmount = channelAmount.subtract(platformAmount).setScale(2, RoundingMode.HALF_UP);
        String status;
        String remark = trimToNull(request.getRemark());
        if (fact == null) {
            status = "UNMATCHED";
            platformAmount = BigDecimal.ZERO;
            diffAmount = channelAmount;
            remark = appendRemark(remark, "No matching payment/refund fact in Payment Runtime");
        } else if (diffAmount.signum() != 0) {
            status = "DISCREPANCY";
            remark = appendRemark(remark, "Channel amount differs from platform amount");
        } else if (fact.finalSettled()) {
            status = "MATCHED";
        } else {
            status = "DISCREPANCY";
            remark = appendRemark(remark, "Matched fact is not in a settled success state: " + fact.factStatus());
        }
        String currency = trimToNull(request.getCurrency());
        if (currency != null) currency = currency.toUpperCase(Locale.ROOT);
        if (fact != null && fact.currency() != null) {
            if (currency != null && !currency.equalsIgnoreCase(fact.currency())) {
                status = "DISCREPANCY";
                remark = appendRemark(remark, "Statement currency differs from platform currency");
            }
            currency = fact.currency();
        }

        ReconciliationRecord record = new ReconciliationRecord();
        record.setTenantId(scope.getTenantId());
        record.setReconciliationNo("REC-" + UUID.randomUUID().toString().replace("-", "")
            .substring(0, 16).toUpperCase(Locale.ROOT));
        record.setChannel(channel);
        record.setAdapterVendor(channel);
        record.setStatementRef(statementKey);
        record.setMatchType(fact == null ? "NONE" : fact.matchType());
        record.setOrderNo(fact != null && fact.orderNo() != null ? fact.orderNo() : trimToNull(request.getOrderNo()));
        record.setPaymentNo(fact != null && fact.paymentNo() != null ? fact.paymentNo() : trimToNull(request.getPaymentNo()));
        record.setRefundNo(fact != null && fact.refundNo() != null ? fact.refundNo() : trimToNull(request.getRefundNo()));
        record.setCurrency(currency);
        record.setPlatformAmount(platformAmount);
        record.setChannelAmount(channelAmount);
        record.setDiffAmount(diffAmount);
        record.setStatus(status);
        record.setRemark(remark);
        return toView(recordRepository.save(record));
    }

    @Transactional(readOnly = true)
    public Map<String, Object> listRecords(int page, int size, String status) {
        return listRecords(page, size, status, null);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> listRecords(int page, int size, String status, String search) {
        TransactionScope scope = TransactionScopeContext.require();
        requireNonGroupTenant(scope);
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 200);
        Pageable pageable = PageRequest.of(safePage, safeSize);
        String normalizedStatus = status == null || status.isBlank() ? null : status.trim().toUpperCase(Locale.ROOT);
        String normalizedSearch = search == null || search.isBlank() ? null
            : "%" + search.trim().toLowerCase(Locale.ROOT) + "%";
        Page<ReconciliationRecord> result;
        if (normalizedSearch != null) {
            result = recordRepository.searchByTenant(
                scope.getTenantId(), normalizedStatus, normalizedSearch, pageable);
        } else if (normalizedStatus != null) {
            result = recordRepository.findByTenantIdAndStatusOrderByCreatedAtDesc(
                scope.getTenantId(), normalizedStatus, pageable);
        } else {
            result = recordRepository.findByTenantIdOrderByCreatedAtDesc(scope.getTenantId(), pageable);
        }
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("content", result.getContent().stream().map(this::toView).toList());
        response.put("total", result.getTotalElements());
        response.put("page", result.getNumber());
        response.put("size", result.getSize());
        response.put("hasNext", result.hasNext());
        response.put("source", "PAYMENT_RUNTIME");
        response.put("enabled", reconciliationEnabled);
        return response;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> summary() {
        TransactionScope scope = TransactionScopeContext.require();
        requireNonGroupTenant(scope);
        List<ReconciliationRecord> records = recordRepository.findAll().stream()
            .filter(r -> scope.getTenantId().equals(r.getTenantId()))
            .toList();
        Map<String, Long> counts = new LinkedHashMap<>();
        counts.put("MATCHED", 0L);
        counts.put("DISCREPANCY", 0L);
        counts.put("UNMATCHED", 0L);
        for (ReconciliationRecord record : records) {
            if (record.getStatus() != null) {
                counts.merge(record.getStatus().toUpperCase(Locale.ROOT), 1L, Long::sum);
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("total", (long) records.size());
        result.put("counts", counts);
        result.put("source", "PAYMENT_RUNTIME");
        result.put("enabled", reconciliationEnabled);
        return result;
    }

    private Fact resolveFact(TransactionScope scope, StatementRequest request) {
        String refundNo = trimToNull(request.getRefundNo());
        if (refundNo != null) {
            PaymentRefund refund = refundRepository
                .findByTenantIdAndRefundNo(scope.getTenantId(), refundNo).orElse(null);
            if (refund != null) return refundFact(refund);
        }
        String rmaNo = trimToNull(request.getRmaNo());
        if (rmaNo != null) {
            PaymentRefund refund = refundRepository
                .findFirstByTenantIdAndRmaNoOrderByCreatedAtDesc(scope.getTenantId(), rmaNo).orElse(null);
            if (refund != null) return refundFact(refund);
        }
        String paymentNo = trimToNull(request.getPaymentNo());
        if (paymentNo != null) {
            PaymentIntent intent = intentRepository
                .findFirstByTenantIdAndPaymentNoOrderByCreatedAtDesc(scope.getTenantId(), paymentNo).orElse(null);
            if (intent != null) return intentFact(intent);
            List<PaymentIntent> all = intentRepository.findByTenantIdOrderByCreatedAtDesc(scope.getTenantId());
            intent = all.stream().filter(i -> paymentNo.equals(i.getPaymentNo())).findFirst().orElse(null);
            if (intent != null) return intentFact(intent);
        }
        String orderNo = trimToNull(request.getOrderNo());
        if (orderNo != null) {
            List<PaymentIntent> intents = intentRepository
                .findByTenantIdAndOrderNoOrderByCreatedAtDesc(scope.getTenantId(), orderNo);
            PaymentIntent succeeded = intents.stream()
                .filter(i -> "SUCCEEDED".equalsIgnoreCase(i.getStatus()))
                .findFirst().orElse(null);
            if (succeeded != null) return intentFact(succeeded);
            if (!intents.isEmpty()) return intentFact(intents.get(0));
        }
        return null;
    }

    private Fact refundFact(PaymentRefund refund) {
        return new Fact("REFUND", refund.getOrderNo(), refund.getPaymentNo(), refund.getRefundNo(),
            refund.getAmount(), refund.getCurrency(), refund.getStatus());
    }

    private Fact intentFact(PaymentIntent intent) {
        return new Fact("PAYMENT", intent.getOrderNo(), intent.getPaymentNo(), null,
            intent.getAmount(), intent.getCurrency(), intent.getStatus());
    }

    private Map<String, Object> toView(ReconciliationRecord record) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", record.getId());
        view.put("reconciliationNo", record.getReconciliationNo());
        view.put("channel", record.getChannel());
        view.put("adapterVendor", record.getAdapterVendor());
        view.put("orderNo", record.getOrderNo());
        view.put("paymentNo", record.getPaymentNo());
        view.put("refundNo", record.getRefundNo());
        view.put("currency", record.getCurrency());
        view.put("statementRef", record.getStatementRef());
        view.put("matchType", record.getMatchType());
        view.put("platformAmount", record.getPlatformAmount());
        view.put("channelAmount", record.getChannelAmount());
        view.put("diffAmount", record.getDiffAmount());
        view.put("status", record.getStatus());
        view.put("remark", record.getRemark());
        view.put("createdAt", record.getCreatedAt());
        view.put("updatedAt", record.getUpdatedAt());
        view.put("source", "PAYMENT_RUNTIME");
        return view;
    }

    private static void requireNonGroupTenant(TransactionScope scope) {
        if ("group".equalsIgnoreCase(scope.getTenantId())) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Group workspace cannot access commercial reconciliation records");
        }
    }

    private static String appendRemark(String existing, String addition) {
        if (existing == null || existing.isBlank()) return addition;
        return existing + "; " + addition;
    }

    private static String lower(String value) {
        String trimmed = trimToNull(value);
        return trimmed == null ? null : trimmed.toLowerCase(Locale.ROOT);
    }

    private static String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) return value.trim();
        }
        return null;
    }

    private record Fact(String matchType, String orderNo, String paymentNo, String refundNo,
                        BigDecimal amount, String currency, String factStatus) {
        boolean finalSettled() {
            return "SUCCEEDED".equalsIgnoreCase(factStatus);
        }
    }
}
