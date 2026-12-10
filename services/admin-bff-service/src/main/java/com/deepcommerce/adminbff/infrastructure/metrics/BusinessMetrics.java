package com.deepcommerce.adminbff.infrastructure.metrics;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class BusinessMetrics {

    private final MeterRegistry meterRegistry;

    private final Counter orderCreatedCounter;
    private final Counter orderConfirmedCounter;
    private final Counter orderCancelledCounter;
    private final Counter orderPaidCounter;
    private final Counter paymentSuccessCounter;
    private final Counter paymentFailedCounter;
    private final Counter paymentRefundedCounter;
    private final Counter inventoryReservedCounter;
    private final Counter inventoryReleasedCounter;
    private final Counter inventoryConfirmedCounter;
    private final Counter sagaStartedCounter;
    private final Counter sagaCompletedCounter;
    private final Counter sagaFailedCounter;
    private final Counter riskReviewTriggeredCounter;
    private final Timer orderProcessingTimer;

    public BusinessMetrics(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;

        this.orderCreatedCounter = Counter.builder("commerce.orders.created")
                .description("Total orders created")
                .register(meterRegistry);

        this.orderConfirmedCounter = Counter.builder("commerce.orders.confirmed")
                .description("Total orders confirmed")
                .register(meterRegistry);

        this.orderCancelledCounter = Counter.builder("commerce.orders.cancelled")
                .description("Total orders cancelled")
                .register(meterRegistry);

        this.orderPaidCounter = Counter.builder("commerce.orders.paid")
                .description("Total orders paid")
                .register(meterRegistry);

        this.paymentSuccessCounter = Counter.builder("commerce.payments.success")
                .description("Total successful payments")
                .register(meterRegistry);

        this.paymentFailedCounter = Counter.builder("commerce.payments.failed")
                .description("Total failed payments")
                .register(meterRegistry);

        this.paymentRefundedCounter = Counter.builder("commerce.payments.refunded")
                .description("Total refunded payments")
                .register(meterRegistry);

        this.inventoryReservedCounter = Counter.builder("commerce.inventory.reserved")
                .description("Total inventory reservations")
                .register(meterRegistry);

        this.inventoryReleasedCounter = Counter.builder("commerce.inventory.released")
                .description("Total inventory releases")
                .register(meterRegistry);

        this.inventoryConfirmedCounter = Counter.builder("commerce.inventory.confirmed")
                .description("Total inventory confirmations")
                .register(meterRegistry);

        this.sagaStartedCounter = Counter.builder("commerce.saga.started")
                .description("Total sagas started")
                .register(meterRegistry);

        this.sagaCompletedCounter = Counter.builder("commerce.saga.completed")
                .description("Total sagas completed")
                .register(meterRegistry);

        this.sagaFailedCounter = Counter.builder("commerce.saga.failed")
                .description("Total sagas failed")
                .register(meterRegistry);

        this.riskReviewTriggeredCounter = Counter.builder("commerce.risk.review.triggered")
                .description("Total risk reviews triggered")
                .register(meterRegistry);

        this.orderProcessingTimer = Timer.builder("commerce.orders.processing.duration")
                .description("Order processing duration in milliseconds")
                .register(meterRegistry);
    }

    // ========== Order Metrics ==========
    public void orderCreated() {
        orderCreatedCounter.increment();
    }

    public void orderConfirmed() {
        orderConfirmedCounter.increment();
    }

    public void orderCancelled() {
        orderCancelledCounter.increment();
    }

    public void orderPaid() {
        orderPaidCounter.increment();
    }

    public void orderFailed(String reason) {
        Counter.builder("commerce.orders.failed")
                .description("Total orders failed")
                .tag("reason", reason != null ? reason : "unknown")
                .register(meterRegistry)
                .increment();
    }

    public Timer.Sample startOrderProcessing() {
        return Timer.start(meterRegistry);
    }

    public void recordOrderProcessing(Timer.Sample sample) {
        sample.stop(orderProcessingTimer);
    }

    // ========== Payment Metrics ==========
    public void paymentSuccess(String channel) {
        paymentSuccessCounter.increment();
    }

    public void paymentFailed(String channel, String reason) {
        paymentFailedCounter.increment();
    }

    public void paymentRefunded() {
        paymentRefundedCounter.increment();
    }

    // ========== Inventory Metrics ==========
    public void inventoryReserved() {
        inventoryReservedCounter.increment();
    }

    public void inventoryReleased() {
        inventoryReleasedCounter.increment();
    }

    public void inventoryConfirmed() {
        inventoryConfirmedCounter.increment();
    }

    public void inventoryReservationFailed(String reason) {
        Counter.builder("commerce.inventory.reservation.failed")
                .description("Total failed inventory reservations")
                .tag("reason", reason != null ? reason : "unknown")
                .register(meterRegistry)
                .increment();
    }

    // ========== Saga Metrics ==========
    public void sagaStarted(String sagaType) {
        sagaStartedCounter.increment();
    }

    public void sagaCompleted(String sagaType) {
        sagaCompletedCounter.increment();
    }

    public void sagaFailed(String sagaType, String reason) {
        sagaFailedCounter.increment();
    }

    // ========== Risk/Compliance Metrics ==========
    public void riskReviewTriggered(String level) {
        riskReviewTriggeredCounter.increment();
    }

    public void complianceCheckFailed(String ruleType) {
        Counter.builder("commerce.compliance.check.failed")
                .description("Total compliance check failures")
                .tag("rule_type", ruleType != null ? ruleType : "unknown")
                .register(meterRegistry)
                .increment();
    }

    // ========== Generic API Metrics ==========
    public void recordApiCall(String endpoint, String method, int status) {
        Counter.builder("commerce.api.calls")
                .description("Total API calls")
                .tag("endpoint", endpoint != null ? endpoint : "unknown")
                .tag("method", method != null ? method : "unknown")
                .tag("status", String.valueOf(status))
                .register(meterRegistry)
                .increment();
    }
}
