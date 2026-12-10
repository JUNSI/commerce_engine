package com.deepcommerce.compliance.adapter.grpc;

import com.deepcommerce.compliance.application.service.ComplianceCheckService;
import com.deepcommerce.proto.compliance.ComplianceCheckRequest;
import com.deepcommerce.proto.compliance.ComplianceCheckResponse;
import com.deepcommerce.proto.compliance.IdentityCheckRequest;
import com.deepcommerce.proto.compliance.IdentityCheckResponse;
import com.deepcommerce.proto.compliance.ComplianceServiceGrpc;
import io.grpc.stub.StreamObserver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.server.service.GrpcService;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * gRPC server for compliance checks.
 * Fail-closed: any exception returns passed=false so caller blocks the order.
 */
@Slf4j
@GrpcService
@RequiredArgsConstructor
public class ComplianceGrpcService extends ComplianceServiceGrpc.ComplianceServiceImplBase {

    private final ComplianceCheckService complianceService;

    @Override
    public void complianceCheck(ComplianceCheckRequest request, StreamObserver<ComplianceCheckResponse> responseObserver) {
        try {
            Map<String, Object> params = new HashMap<>();
            params.put("orderId", request.getOrderId());
            params.put("cartId", request.getCartId());
            params.put("lineItems", request.getLineItemsList());
            params.put("shippingAddressRef", request.getShippingAddressRef());
            params.put("country", request.getCountry());

            var check = complianceService.check(params);
            ComplianceCheckResponse resp = ComplianceCheckResponse.newBuilder()
                    .setPassed(check.getPassed())
                    .addAllViolations(parseViolations(check.getResultJson()))
                    .setRuleId(check.getRuleId() != null ? check.getRuleId() : "DEFAULT")
                    .setRuleVersion(check.getRuleVersion() != null ? check.getRuleVersion() : "1")
                    .setDecisionSource(check.getPassed() ? "rule_engine" : "blacklist_or_rule")
                    .build();
            responseObserver.onNext(resp);
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Compliance check gRPC error for order={}", request.getOrderId(), e);
            // Fail-closed: unavailable -> block
            responseObserver.onNext(ComplianceCheckResponse.newBuilder()
                    .setPassed(false)
                    .addAllViolations(List.of("compliance.service.unavailable"))
                    .setRuleId("FALLBACK")
                    .setRuleVersion("1")
                    .setDecisionSource("fallback")
                    .build());
            responseObserver.onCompleted();
        }
    }

    @Override
    public void identityCheck(IdentityCheckRequest request, StreamObserver<IdentityCheckResponse> responseObserver) {
        try {
            var result = complianceService.identityCheck(
                    request.getCustomerId(), request.getCountry());
            IdentityCheckResponse resp = IdentityCheckResponse.newBuilder()
                    .setRequired(Boolean.TRUE.equals(result.get("required")))
                    .setPassed(Boolean.TRUE.equals(result.get("passed")))
                    .setRuleId((String) result.get("ruleId"))
                    .build();
            responseObserver.onNext(resp);
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Identity check gRPC error for cart={}", request.getCartId(), e);
            // Fail-closed: unavailable -> block
            responseObserver.onNext(IdentityCheckResponse.newBuilder()
                    .setRequired(true)
                    .setPassed(false)
                    .setRuleId("FALLBACK")
                    .build());
            responseObserver.onCompleted();
        }
    }

    @SuppressWarnings("unchecked")
    private List<String> parseViolations(String json) {
        try {
            if (json == null || json.isBlank()) return List.of();
            // Quick heuristic: extract violation messages from JSON
            java.util.regex.Pattern p = java.util.regex.Pattern.compile("\"message\"\s*:\s*\"([^\"]+)\"");
            java.util.regex.Matcher m = p.matcher(json);
            java.util.List<String> list = new java.util.ArrayList<>();
            while (m.find()) list.add(m.group(1));
            return list.isEmpty() ? List.of() : list;
        } catch (Exception e) {
            return List.of();
        }
    }
}
