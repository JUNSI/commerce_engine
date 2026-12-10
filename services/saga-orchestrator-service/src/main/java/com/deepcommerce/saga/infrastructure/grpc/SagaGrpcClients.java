package com.deepcommerce.saga.infrastructure.grpc;

import com.deepcommerce.proto.care.CareServiceGrpc;
import com.deepcommerce.proto.compliance.ComplianceServiceGrpc;
import com.deepcommerce.detection.v1.RiskServiceGrpc;
import com.deepcommerce.proto.cart.CartServiceGrpc;
import com.deepcommerce.proto.inventory.InventoryServiceGrpc;
import com.deepcommerce.proto.order.OrderServiceGrpc;
import com.deepcommerce.proto.payment.PaymentServiceGrpc;
import net.devh.boot.grpc.client.inject.GrpcClient;
import org.springframework.stereotype.Component;

@Component
public class SagaGrpcClients {

    @GrpcClient("order-service")
    private OrderServiceGrpc.OrderServiceBlockingStub orderStub;

    @GrpcClient("payment-service")
    private PaymentServiceGrpc.PaymentServiceBlockingStub paymentStub;

    @GrpcClient("inventory-service")
    private InventoryServiceGrpc.InventoryServiceBlockingStub inventoryStub;

    @GrpcClient("compliance-service")
    private ComplianceServiceGrpc.ComplianceServiceBlockingStub complianceStub;

    @GrpcClient("detection-service")
    private RiskServiceGrpc.RiskServiceBlockingStub detectionStub;

    @GrpcClient("care-service")
    private CareServiceGrpc.CareServiceBlockingStub careStub;

    @GrpcClient("cart-service")
    private CartServiceGrpc.CartServiceBlockingStub cartStub;

    public OrderServiceGrpc.OrderServiceBlockingStub order() {
        return orderStub;
    }

    public PaymentServiceGrpc.PaymentServiceBlockingStub payment() {
        return paymentStub;
    }

    public InventoryServiceGrpc.InventoryServiceBlockingStub inventory() {
        return inventoryStub;
    }

    public ComplianceServiceGrpc.ComplianceServiceBlockingStub compliance() {
        return complianceStub;
    }

    public RiskServiceGrpc.RiskServiceBlockingStub detection() {
        return detectionStub;
    }

    public CareServiceGrpc.CareServiceBlockingStub care() {
        return careStub;
    }

    public CartServiceGrpc.CartServiceBlockingStub cart() {
        return cartStub;
    }
}
