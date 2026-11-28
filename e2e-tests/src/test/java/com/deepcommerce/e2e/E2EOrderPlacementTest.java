package com.deepcommerce.e2e;

import org.junit.jupiter.api.*;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.*;

/**
 * E2E: Full order-placement chain
 * Precondition: order-service(8081), payment-service(8082), inventory-service(8083) running
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class E2EOrderPlacementTest {

    private static String orderNo;
    private static String paymentNo;
    private static String reservationNo;
    private static final String IDEMPOTENCY_KEY = java.util.UUID.randomUUID().toString();

    @Test
    @Order(1)
    @DisplayName("Step 1: Create order → DRAFT")
    void shouldCreateOrderAsDraft() {
        orderNo = given()
            .header("Idempotency-Key", IDEMPOTENCY_KEY)
            .header("X-Channel", "WEB")
            .contentType("application/json")
            .body("{\"customerId\":1,\"amount\":100.00,\"currency\":\"CNY\",\"items\":[{\"sku\":\"SKU001\",\"quantity\":1,\"price\":100.00}]}")
        .when()
            .post("http://localhost:8081/api/v1/orders")
        .then()
            .statusCode(201)
            .body("data.orderNo", notNullValue())
            .body("data.status", equalTo("DRAFT"))
            .extract().path("data.orderNo");
    }

    @Test
    @Order(2)
    @DisplayName("Step 2: Confirm order → CONFIRMED (with risk check)")
    void shouldConfirmOrder() {
        given()
            .header("Idempotency-Key", java.util.UUID.randomUUID().toString())
            .contentType("application/json")
        .when()
            .post("http://localhost:8081/api/v1/orders/by-order-no/" + orderNo + "/confirm")
        .then()
            .statusCode(200)
            .body("data.status", equalTo("CONFIRMED"));
    }

    @Test
    @Order(3)
    @DisplayName("Step 3: Create payment → PENDING")
    void shouldCreatePayment() {
        paymentNo = given()
            .header("Idempotency-Key", java.util.UUID.randomUUID().toString())
            .contentType("application/json")
            .body("{\"orderNo\":\"" + orderNo + "\",\"amount\":100.00,\"currency\":\"CNY\",\"method\":\"ALIPAY\"}")
        .when()
            .post("http://localhost:8082/api/v1/payments")
        .then()
            .statusCode(200)
            .body("data.paymentNo", notNullValue())
            .body("data.status", equalTo("PENDING"))
            .extract().path("data.paymentNo");
    }

    @Test
    @Order(4)
    @DisplayName("Step 4: Reserve inventory")
    void shouldReserveInventory() {
        reservationNo = given()
            .header("Idempotency-Key", java.util.UUID.randomUUID().toString())
            .contentType("application/json")
            .body("{\"sku\":\"SKU001\",\"quantity\":1,\"source\":\"WEB\",\"orderId\":\"" + orderNo + "\",\"expireMinutes\":30}")
        .when()
            .post("http://localhost:8083/api/v1/inventory/reserve")
        .then()
            .statusCode(200)
            .body("data.reservationNo", notNullValue())
            .body("data.status", equalTo("ACTIVE"))
            .extract().path("data.reservationNo");
    }

    @Test
    @Order(5)
    @DisplayName("Step 5: Mark payment as paid → SUCCESS")
    void shouldMarkPaymentPaid() {
        given()
            .header("Idempotency-Key", java.util.UUID.randomUUID().toString())
            .contentType("application/json")
            .body("{\"thirdPartyTxId\":\"TX_" + System.currentTimeMillis() + "\"}")
        .when()
            .post("http://localhost:8082/api/v1/payments/by-payment-no/" + paymentNo + "/mark-paid")
        .then()
            .statusCode(200)
            .body("data.status", equalTo("SUCCESS"));
    }

    @Test
    @Order(6)
    @DisplayName("Step 6: Order transitions to PAID")
    void shouldTransitionOrderToPaid() {
        given()
        .when()
            .get("http://localhost:8081/api/v1/orders/by-order-no/" + orderNo)
        .then()
            .statusCode(200)
            .body("data.status", equalTo("PAID"));
    }

    @Test
    @Order(7)
    @DisplayName("Step 7: Convert reservation to hold (ALLOCATED)")
    void shouldConvertReservationToHold() {
        given()
            .header("Idempotency-Key", java.util.UUID.randomUUID().toString())
            .contentType("application/json")
        .when()
            .post("http://localhost:8083/api/v1/inventory/reservations/" + reservationNo + "/convert")
        .then()
            .statusCode(200)
            .body("data.status", equalTo("CONVERTED"));
    }

    @Test
    @Order(8)
    @DisplayName("Step 8: Simulate OMS allocated → ALLOCATED")
    void shouldAllocateOrder() {
        given()
            .header("Idempotency-Key", java.util.UUID.randomUUID().toString())
            .contentType("application/json")
        .when()
            .post("http://localhost:8081/api/v1/orders/by-order-no/" + orderNo + "/allocated")
        .then()
            .statusCode(200)
            .body("data.status", equalTo("ALLOCATED"));
    }

    @Test
    @Order(9)
    @DisplayName("Step 9: Simulate logistics shipped → SHIPPED")
    void shouldShipOrder() {
        given()
            .header("Idempotency-Key", java.util.UUID.randomUUID().toString())
            .contentType("application/json")
            .body("{\"trackingNo\":\"SF" + System.currentTimeMillis() + "\"}")
        .when()
            .post("http://localhost:8081/api/v1/orders/by-order-no/" + orderNo + "/shipped")
        .then()
            .statusCode(200)
            .body("data.status", equalTo("SHIPPED"));
    }

    @Test
    @Order(10)
    @DisplayName("Step 10: Simulate logistics delivered → DELIVERED")
    void shouldDeliverOrder() {
        given()
            .header("Idempotency-Key", java.util.UUID.randomUUID().toString())
            .contentType("application/json")
        .when()
            .post("http://localhost:8081/api/v1/orders/by-order-no/" + orderNo + "/delivered")
        .then()
            .statusCode(200)
            .body("data.status", equalTo("DELIVERED"));
    }

    @Test
    @Order(11)
    @DisplayName("Step 11: Idempotency — duplicate create returns same order")
    void shouldReturnSameOrderForDuplicateIdempotencyKey() {
        given()
            .header("Idempotency-Key", IDEMPOTENCY_KEY)
            .header("X-Channel", "WEB")
            .contentType("application/json")
            .body("{\"customerId\":1,\"amount\":999.00,\"currency\":\"CNY\"}")
        .when()
            .post("http://localhost:8081/api/v1/orders")
        .then()
            .statusCode(201)
            .body("data.orderNo", equalTo(orderNo));
    }
}
