package com.deepcommerce.detection.adapter.grpc;

import com.deepcommerce.detection.application.service.RiskCheckService;
import com.deepcommerce.detection.v1.Detection;
import com.deepcommerce.detection.v1.RiskServiceGrpc;
import io.grpc.stub.StreamObserver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.server.service.GrpcService;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * gRPC server for risk detection.
 * Fail-safe: if service unavailable, return REVIEW (not REJECT) to avoid blocking legitimate orders.
 */
@Slf4j
@GrpcService
@RequiredArgsConstructor
public class RiskGrpcService extends RiskServiceGrpc.RiskServiceImplBase {

    private final RiskCheckService riskCheckService;

    @Override
    public void riskCheck(Detection.RiskCheckRequest request, StreamObserver<Detection.RiskCheckResponse> responseObserver) {
        try {
            Map<String, Object> params = new HashMap<>();
            params.put("orderId", request.getOrderId());
            params.put("customerId", request.getCustomerId());
            params.put("deviceFingerprint", request.getDeviceFingerprint());
            params.put("channel", request.getChannel());

            var check = riskCheckService.evaluate(params);
            Detection.RiskCheckResponse resp = Detection.RiskCheckResponse.newBuilder()
                    .setDecision(check.getDecision())
                    .setRiskScore(check.getRiskScore())
                    .addAllReasons(parseReasons(check.getTriggeredRulesJson()))
                    .build();
            responseObserver.onNext(resp);
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Risk check gRPC error for order={}", request.getOrderId(), e);
            // Fail-safe: unavailable -> REVIEW (not REJECT)
            responseObserver.onNext(Detection.RiskCheckResponse.newBuilder()
                    .setDecision("REVIEW")
                    .setRiskScore(50)
                    .addAllReasons(List.of("detection.service.unavailable"))
                    .build());
            responseObserver.onCompleted();
        }
    }

    @SuppressWarnings("unchecked")
    private List<String> parseReasons(String json) {
        try {
            if (json == null || json.isBlank()) return List.of();
            java.util.regex.Pattern p = java.util.regex.Pattern.compile("\"ruleName\"\s*:\s*\"([^\"]+)\"");
            java.util.regex.Matcher m = p.matcher(json);
            java.util.List<String> list = new java.util.ArrayList<>();
            while (m.find()) list.add(m.group(1));
            return list.isEmpty() ? List.of() : list;
        } catch (Exception e) {
            return List.of();
        }
    }
}
