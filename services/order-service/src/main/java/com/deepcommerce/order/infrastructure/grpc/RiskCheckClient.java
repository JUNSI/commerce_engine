package com.deepcommerce.order.infrastructure.grpc;

import com.deepcommerce.detection.v1.Detection;
import com.deepcommerce.detection.v1.RiskServiceGrpc;
import io.grpc.StatusRuntimeException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.client.inject.GrpcClient;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class RiskCheckClient {

    @GrpcClient("detection-service")
    private RiskServiceGrpc.RiskServiceBlockingStub riskServiceStub;

    public Detection.RiskCheckResponse checkRisk(String orderNo, Long customerId, String channel) {
        try {
            Detection.RiskCheckRequest request = Detection.RiskCheckRequest.newBuilder()
                    .setOrderId(orderNo)
                    .setCustomerId(customerId != null ? String.valueOf(customerId) : "")
                    .setChannel(channel != null ? channel : "")
                    .build();
            Detection.RiskCheckResponse response = riskServiceStub.riskCheck(request);
            log.info("Risk check for order {}: decision={}, score={}", orderNo, response.getDecision(), response.getRiskScore());
            return response;
        } catch (StatusRuntimeException e) {
            log.error("Risk check RPC failed for order {}: {}", orderNo, e.getStatus());
            // fail-safe: return REVIEW on error
            return Detection.RiskCheckResponse.newBuilder()
                    .setDecision("REVIEW")
                    .setRiskScore(50)
                    .addReasons("RPC_ERROR: " + e.getMessage())
                    .build();
        }
    }
}
