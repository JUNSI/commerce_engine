package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * Developer Portal APIs for schema and service discovery.
 *
 * NOTE: Event schemas and gRPC services are currently statically defined here.
 * In production, these should be sourced from a Schema Registry (e.g., Confluent)
 * or a Proto Registry (e.g., Buf) respectively.
 */
@Slf4j
@RestController
@RequestMapping("/admin/api/v1")
public class DevPortalController {

    // ========== Event Schemas ==========

    @RequirePermission("dp:api:view")
    @GetMapping("/event-schemas")
    public Result<List<Map<String, Object>>> listEventSchemas() {
        List<Map<String, Object>> schemas = List.of(
                Map.of(
                        "name", "order.created",
                        "ceType", "com.deepcommerce.order.created",
                        "status", "frozen-v0.1",
                        "description", "订单创建事件（draft / confirmed）",
                        "example", eventExampleOrderCreated()
                ),
                Map.of(
                        "name", "order.confirmed",
                        "ceType", "com.deepcommerce.order.confirmed",
                        "status", "frozen-v0.1",
                        "description", "订单 ECOM 确认通过",
                        "example", eventExampleOrderConfirmed()
                ),
                Map.of(
                        "name", "order.paid",
                        "ceType", "com.deepcommerce.order.paid",
                        "status", "frozen-v0.1",
                        "description", "订单支付完成",
                        "example", eventExampleOrderPaid()
                ),
                Map.of(
                        "name", "order.cancelled",
                        "ceType", "com.deepcommerce.order.cancelled",
                        "status", "frozen-v0.1",
                        "description", "订单取消",
                        "example", eventExampleOrderCancelled()
                ),
                Map.of(
                        "name", "payment.created",
                        "ceType", "com.deepcommerce.payment.created",
                        "status", "frozen-v0.1",
                        "description", "支付单创建",
                        "example", eventExamplePaymentCreated()
                ),
                Map.of(
                        "name", "payment.completed",
                        "ceType", "com.deepcommerce.payment.completed",
                        "status", "frozen-v0.1",
                        "description", "支付完成（第三方回调确认）",
                        "example", eventExamplePaymentCompleted()
                ),
                Map.of(
                        "name", "payment.refunded",
                        "ceType", "com.deepcommerce.payment.refunded",
                        "status", "frozen-v0.1",
                        "description", "退款完成",
                        "example", eventExamplePaymentRefunded()
                ),
                Map.of(
                        "name", "inventory.reserved",
                        "ceType", "com.deepcommerce.inventory.reserved",
                        "status", "frozen-v0.1",
                        "description", "库存预占成功",
                        "example", eventExampleInventoryReserved()
                ),
                Map.of(
                        "name", "inventory.released",
                        "ceType", "com.deepcommerce.inventory.released",
                        "status", "frozen-v0.1",
                        "description", "库存释放",
                        "example", eventExampleInventoryReleased()
                ),
                Map.of(
                        "name", "cart.checkout.created",
                        "ceType", "com.deepcommerce.cart.checkout.created",
                        "status", "frozen-v0.1",
                        "description", "结账篮创建（主篮分拆）",
                        "example", eventExampleCartCheckoutCreated()
                ),
                Map.of(
                        "name", "catalog.synced",
                        "ceType", "com.deepcommerce.catalog.synced",
                        "status", "frozen-v0.1",
                        "description", "商品目录同步完成（ES 索引）",
                        "example", eventExampleCatalogSynced()
                ),
                Map.of(
                        "name", "customer.registered",
                        "ceType", "com.deepcommerce.customer.registered",
                        "status", "frozen-v0.1",
                        "description", "客户注册完成",
                        "example", eventExampleCustomerRegistered()
                ),
                Map.of(
                        "name", "notification.sent",
                        "ceType", "com.deepcommerce.notification.sent",
                        "status", "frozen-v0.1",
                        "description", "通知发送成功",
                        "example", eventExampleNotificationSent()
                ),
                Map.of(
                        "name", "oms.allocated",
                        "ceType", "com.deepcommerce.oms.allocated",
                        "status", "frozen-v0.1",
                        "description", "OMS 配货完成",
                        "example", eventExampleOmsAllocated()
                ),
                Map.of(
                        "name", "oms.handoff.accepted",
                        "ceType", "com.deepcommerce.oms.handoff.accepted",
                        "status", "frozen-v0.1",
                        "description", "OMS 接单确认（Saga 交接等待事件）",
                        "example", eventExampleOmsHandoffAccepted()
                ),
                Map.of(
                        "name", "oms.shipped",
                        "ceType", "com.deepcommerce.oms.shipped",
                        "status", "skeleton",
                        "description", "OMS 发货事件（运单号/OMS 单据）",
                        "example", eventExampleOmsShipped()
                ),
                Map.of(
                        "name", "store.updated",
                        "ceType", "com.deepcommerce.store.updated",
                        "status", "skeleton",
                        "description", "门店主数据更新事件",
                        "example", eventExampleStoreUpdated()
                ),
                Map.of(
                        "name", "logistics.delivered",
                        "ceType", "com.deepcommerce.logistics.delivered",
                        "status", "frozen-v0.1",
                        "description", "物流妥投",
                        "example", eventExampleLogisticsDelivered()
                )
        );
        return Result.ok(schemas, TraceContext.getOrCreate());
    }

    // ========== gRPC Services ==========

    @RequirePermission("dp:api:view")
    @GetMapping("/grpc-services")
    public Result<List<Map<String, Object>>> listGrpcServices() {
        List<Map<String, Object>> services = List.of(
                Map.of(
                        "name", "OrderService",
                        "package", "com.deepcommerce.proto.order",
                        "methods", List.of(
                                Map.of("name", "Confirm", "request", "ConfirmRequest", "response", "OrderResponse", "description", "确认草稿订单"),
                                Map.of("name", "CancelDraft", "request", "CancelDraftRequest", "response", "OrderResponse", "description", "取消草稿订单"),
                                Map.of("name", "SetRiskState", "request", "SetRiskStateRequest", "response", "OrderResponse", "description", "设置风控状态")
                        ),
                        "messages", List.of(
                                Map.of("name", "ConfirmRequest", "fields", ListOf(
                                        field("order_id", "string", 1)
                                )),
                                Map.of("name", "CancelDraftRequest", "fields", ListOf(
                                        field("order_id", "string", 1)
                                )),
                                Map.of("name", "SetRiskStateRequest", "fields", ListOf(
                                        field("order_id", "string", 1),
                                        field("decision", "string", 2)
                                )),
                                Map.of("name", "OrderResponse", "fields", ListOf(
                                        field("order_id", "string", 1),
                                        field("status", "string", 2)
                                ))
                        )
                ),
                Map.of(
                        "name", "PaymentService",
                        "package", "com.deepcommerce.proto.payment",
                        "methods", List.of(
                                Map.of("name", "Create", "request", "CreateRequest", "response", "PaymentResponse", "description", "创建支付"),
                                Map.of("name", "Close", "request", "CloseRequest", "response", "PaymentResponse", "description", "关闭支付"),
                                Map.of("name", "Refund", "request", "RefundRequest", "response", "PaymentResponse", "description", "退款")
                        ),
                        "messages", List.of(
                                Map.of("name", "CreateRequest", "fields", ListOf(
                                        field("order_id", "string", 1),
                                        field("amount", "string", 2),
                                        field("currency", "string", 3)
                                )),
                                Map.of("name", "CloseRequest", "fields", ListOf(
                                        field("payment_id", "string", 1)
                                )),
                                Map.of("name", "RefundRequest", "fields", ListOf(
                                        field("payment_id", "string", 1),
                                        field("amount", "string", 2)
                                )),
                                Map.of("name", "PaymentResponse", "fields", ListOf(
                                        field("payment_id", "string", 1),
                                        field("status", "string", 2)
                                ))
                        )
                ),
                Map.of(
                        "name", "InventoryService",
                        "package", "com.deepcommerce.proto.inventory",
                        "methods", List.of(
                                Map.of("name", "Reserve", "request", "ReserveRequest", "response", "InventoryResponse", "description", "库存预占"),
                                Map.of("name", "Release", "request", "ReleaseRequest", "response", "InventoryResponse", "description", "库存释放"),
                                Map.of("name", "ConvertHold", "request", "ConvertHoldRequest", "response", "InventoryResponse", "description", "Hold 转 Reservation"),
                                Map.of("name", "ExtendReservation", "request", "ExtendRequest", "response", "InventoryResponse", "description", "延长预留 TTL")
                        ),
                        "messages", List.of(
                                Map.of("name", "ReserveRequest", "fields", ListOf(
                                        field("sku_id", "string", 1),
                                        field("channel_id", "string", 2),
                                        field("quantity", "int32", 3),
                                        field("source", "string", 4)
                                )),
                                Map.of("name", "ReleaseRequest", "fields", ListOf(
                                        field("reservation_id", "string", 1)
                                )),
                                Map.of("name", "ConvertHoldRequest", "fields", ListOf(
                                        field("hold_id", "string", 1)
                                )),
                                Map.of("name", "ExtendRequest", "fields", ListOf(
                                        field("reservation_id", "string", 1),
                                        field("hours", "int32", 2)
                                )),
                                Map.of("name", "InventoryResponse", "fields", ListOf(
                                        field("reservation_id", "string", 1),
                                        field("status", "string", 2)
                                ))
                        )
                )
        );
        return Result.ok(services, TraceContext.getOrCreate());
    }

    // ========== Helpers ==========

    @SafeVarargs
    private static List<Map<String, Object>> ListOf(Map<String, Object>... items) {
        return List.of(items);
    }

    private static Map<String, Object> field(String name, String type, int number) {
        return Map.of("name", name, "type", type, "number", number);
    }

    // ========== Event Examples ==========

    private static String eventExampleOrderCreated() {
        return """
                {
                  "specversion": "1.0",
                  "type": "com.deepcommerce.order.created",
                  "source": "order-service",
                  "id": "uuid-v7",
                  "time": "2024-11-20T10:00:00Z",
                  "subject": "ord-001",
                  "channel": "WEB",
                  "storecode": "SH001",
                  "traceid": "trace-xxx",
                  "bizkey": "ord-001",
                  "data": {
                    "orderId": "ord-001",
                    "orderNumber": "ORD20241120001",
                    "channel": "WEB",
                    "storeCode": "SH001",
                    "customerId": "cust-001",
                    "guest": false,
                    "draft": false,
                    "total": { "currency": "CNY", "amount": "2999.00" },
                    "items": [{ "skuId": "SKU001", "qty": 1 }],
                    "sourceCartId": "cart-001"
                  }
                }
                """.trim();
    }

    private static String eventExampleOrderConfirmed() {
        return """
                {
                  "specversion": "1.0",
                  "type": "com.deepcommerce.order.confirmed",
                  "source": "order-service",
                  "id": "uuid",
                  "time": "2024-11-20T10:05:00Z",
                  "subject": "ord-001",
                  "channel": "WEB",
                  "traceid": "trace-xxx",
                  "bizkey": "ord-001",
                  "data": { "orderId": "ord-001", "status": "CONFIRMED" }
                }
                """.trim();
    }

    private static String eventExampleOrderPaid() {
        return """
                {
                  "specversion": "1.0",
                  "type": "com.deepcommerce.order.paid",
                  "source": "order-service",
                  "id": "uuid",
                  "time": "2024-11-20T10:10:00Z",
                  "subject": "ord-001",
                  "channel": "WEB",
                  "traceid": "trace-xxx",
                  "bizkey": "ord-001",
                  "data": { "orderId": "ord-001", "paymentId": "pay-001" }
                }
                """.trim();
    }

    private static String eventExampleOrderCancelled() {
        return """
                {
                  "specversion": "1.0",
                  "type": "com.deepcommerce.order.cancelled",
                  "source": "order-service",
                  "id": "uuid",
                  "time": "2024-11-20T10:15:00Z",
                  "subject": "ord-001",
                  "channel": "WEB",
                  "traceid": "trace-xxx",
                  "bizkey": "ord-001",
                  "data": { "orderId": "ord-001", "reason": "用户取消" }
                }
                """.trim();
    }

    private static String eventExamplePaymentCreated() {
        return """
                {
                  "specversion": "1.0",
                  "type": "com.deepcommerce.payment.created",
                  "source": "payment-service",
                  "id": "uuid",
                  "time": "2024-11-20T10:00:01Z",
                  "subject": "pay-001",
                  "channel": "WEB",
                  "traceid": "trace-xxx",
                  "bizkey": "pay-001",
                  "data": {
                    "paymentId": "pay-001",
                    "orderId": "ord-001",
                    "method": "alipay",
                    "amount": { "currency": "CNY", "amount": "2999.00" }
                  }
                }
                """.trim();
    }

    private static String eventExamplePaymentCompleted() {
        return """
                {
                  "specversion": "1.0",
                  "type": "com.deepcommerce.payment.completed",
                  "source": "payment-service",
                  "id": "uuid",
                  "time": "2024-11-20T10:05:00Z",
                  "subject": "pay-001",
                  "channel": "WEB",
                  "traceid": "trace-xxx",
                  "bizkey": "pay-001",
                  "data": {
                    "paymentId": "pay-001",
                    "orderId": "ord-001",
                    "thirdPartyTradeNo": "20241120001",
                    "method": "alipay",
                    "paidAt": "2024-11-20T10:05:00Z",
                    "amount": { "currency": "CNY", "amount": "2999.00" }
                  }
                }
                """.trim();
    }

    private static String eventExamplePaymentRefunded() {
        return """
                {
                  "specversion": "1.0",
                  "type": "com.deepcommerce.payment.refunded",
                  "source": "payment-service",
                  "id": "uuid",
                  "time": "2024-11-20T10:20:00Z",
                  "subject": "pay-001",
                  "channel": "WEB",
                  "traceid": "trace-xxx",
                  "bizkey": "pay-001",
                  "data": {
                    "paymentId": "pay-001",
                    "orderId": "ord-001",
                    "refundAmount": { "currency": "CNY", "amount": "2999.00" }
                  }
                }
                """.trim();
    }

    private static String eventExampleInventoryReserved() {
        return """
                {
                  "specversion": "1.0",
                  "type": "com.deepcommerce.inventory.reserved",
                  "source": "inventory-service",
                  "id": "uuid",
                  "time": "2024-11-20T10:05:01Z",
                  "subject": "res-001",
                  "channel": "WEB",
                  "traceid": "trace-xxx",
                  "bizkey": "res-001",
                  "data": {
                    "reservationId": "res-001",
                    "orderId": "ord-001",
                    "skuId": "SKU001",
                    "channelId": "WEB",
                    "qty": 1,
                    "state": "FULL",
                    "source": "ORDER_RESERVE",
                    "expireAt": "2024-11-20T10:35:01Z"
                  }
                }
                """.trim();
    }

    private static String eventExampleInventoryReleased() {
        return """
                {
                  "specversion": "1.0",
                  "type": "com.deepcommerce.inventory.released",
                  "source": "inventory-service",
                  "id": "uuid",
                  "time": "2024-11-20T10:15:01Z",
                  "subject": "res-001",
                  "channel": "WEB",
                  "traceid": "trace-xxx",
                  "bizkey": "res-001",
                  "data": {
                    "reservationId": "res-001",
                    "orderId": "ord-001",
                    "skuId": "SKU001",
                    "reason": "order cancelled"
                  }
                }
                """.trim();
    }

    private static String eventExampleCartCheckoutCreated() {
        return """
                {
                  "specversion": "1.0",
                  "type": "com.deepcommerce.cart.checkout.created",
                  "source": "cart-service",
                  "id": "uuid",
                  "time": "2024-11-20T10:00:00Z",
                  "subject": "cart-001",
                  "channel": "WEB",
                  "traceid": "trace-xxx",
                  "bizkey": "cart-001",
                  "data": {
                    "cartId": "cart-001",
                    "checkoutCartId": "ckt-001",
                    "lineIds": ["line-1"]
                  }
                }
                """.trim();
    }

    private static String eventExampleCatalogSynced() {
        return """
                {
                  "specversion": "1.0",
                  "type": "com.deepcommerce.catalog.synced",
                  "source": "catalog-service",
                  "id": "uuid",
                  "time": "2024-11-20T07:05:00Z",
                  "subject": "catalog",
                  "channel": "SYSTEM",
                  "traceid": "trace-xxx",
                  "bizkey": "catalog",
                  "data": {
                    "syncId": "sync-001",
                    "productCount": 12500,
                    "durationMs": 300000
                  }
                }
                """.trim();
    }

    private static String eventExampleCustomerRegistered() {
        return """
                {
                  "specversion": "1.0",
                  "type": "com.deepcommerce.customer.registered",
                  "source": "customer-service",
                  "id": "uuid",
                  "time": "2024-11-20T10:00:00Z",
                  "subject": "cust-001",
                  "channel": "WEB",
                  "traceid": "trace-xxx",
                  "bizkey": "cust-001",
                  "data": {
                    "customerId": "cust-001",
                    "email": "user@example.com",
                    "mobile": "13800138000"
                  }
                }
                """.trim();
    }

    private static String eventExampleNotificationSent() {
        return """
                {
                  "specversion": "1.0",
                  "type": "com.deepcommerce.notification.sent",
                  "source": "notification-service",
                  "id": "uuid",
                  "time": "2024-11-20T10:05:02Z",
                  "subject": "notif-001",
                  "channel": "WEB",
                  "traceid": "trace-xxx",
                  "bizkey": "notif-001",
                  "data": {
                    "notificationId": "notif-001",
                    "type": "SMS",
                    "recipient": "13800138000",
                    "status": "DELIVERED"
                  }
                }
                """.trim();
    }

    private static String eventExampleOmsAllocated() {
        return """
                {
                  "specversion": "1.0",
                  "type": "com.deepcommerce.oms.allocated",
                  "source": "oms-adapter",
                  "id": "uuid",
                  "time": "2024-11-20T10:30:00Z",
                  "subject": "ord-001",
                  "channel": "WEB",
                  "traceid": "trace-xxx",
                  "bizkey": "ord-001",
                  "data": {
                    "orderId": "ord-001",
                    "omsId": "oms-001",
                    "warehouseCode": "WH01"
                  }
                }
                """.trim();
    }

    private static String eventExampleOmsHandoffAccepted() {
        return """
                {
                  "specversion": "1.0",
                  "type": "com.deepcommerce.oms.handoff.accepted",
                  "source": "order-service",
                  "id": "uuid",
                  "time": "2024-11-20T10:32:00Z",
                  "subject": "ord-001",
                  "channel": "WEB",
                  "traceid": "trace-xxx",
                  "bizkey": "ord-001",
                  "data": {
                    "handoffId": "handoff-001",
                    "orderId": "ord-001",
                    "vendor": "baison",
                    "adapterVersion": "2.1.0",
                    "acceptedAt": "2024-11-20T10:32:00Z"
                  }
                }
                """.trim();
    }

    private static String eventExampleOmsShipped() {
        return """
                {
                  "specversion": "1.0",
                  "type": "com.deepcommerce.oms.shipped",
                  "source": "order-service",
                  "id": "uuid",
                  "time": "2024-11-20T13:30:00Z",
                  "subject": "ord-001",
                  "channel": "WEB",
                  "traceid": "trace-xxx",
                  "bizkey": "ord-001",
                  "data": {
                    "omsId": "OMS-001",
                    "orderId": "ord-001",
                    "shipmentId": "SF1234567890"
                  }
                }
                """.trim();
    }

    private static String eventExampleStoreUpdated() {
        return """
                {
                  "specversion": "1.0",
                  "type": "com.deepcommerce.store.updated",
                  "source": "store-service",
                  "id": "uuid",
                  "time": "2024-11-20T08:00:00Z",
                  "subject": "store-001",
                  "channel": "SYSTEM",
                  "traceid": "trace-xxx",
                  "bizkey": "store-001",
                  "data": {
                    "storeId": "store-001",
                    "status": "ACTIVE",
                    "updatedAt": "2024-11-20T08:00:00Z"
                  }
                }
                """.trim();
    }

    private static String eventExampleLogisticsDelivered() {
        return """
                {
                  "specversion": "1.0",
                  "type": "com.deepcommerce.logistics.delivered",
                  "source": "delivery-service",
                  "id": "uuid",
                  "time": "2024-11-20T14:00:00Z",
                  "subject": "ord-001",
                  "channel": "WEB",
                  "traceid": "trace-xxx",
                  "bizkey": "ord-001",
                  "data": {
                    "orderId": "ord-001",
                    "trackingNumber": "SF123456",
                    "deliveredAt": "2024-11-20T14:00:00Z"
                  }
                }
                """.trim();
    }
}
