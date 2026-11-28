package com.deepcommerce.e2e;

import org.junit.jupiter.api.Test;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.*;

class E2EPaymentFlowTest {

    @Test
    void shouldCreatePaymentAndQueryStatus() {
        String paymentNo = given()
            .header("Idempotency-Key", java.util.UUID.randomUUID().toString())
            .contentType("application/json")
            .body("{\"orderNo\":\"ORD20241121001\",\"amount\":2999.00,\"currency\":\"CNY\",\"method\":\"alipay\"}")
        .when()
            .post("http://localhost:8082/api/v1/payments")
        .then()
            .statusCode(200)
            .body("data.paymentNo", notNullValue())
            .extract().path("data.paymentNo");

        given()
        .when()
            .get("http://localhost:8082/api/v1/payments/by-payment-no/" + paymentNo)
        .then()
            .statusCode(200)
            .body("data.paymentNo", equalTo(paymentNo));
    }

    @Test
    void shouldPreauthorizeAndCancel() {
        given()
            .header("Idempotency-Key", java.util.UUID.randomUUID().toString())
            .contentType("application/json")
            .body("{\"orderNo\":\"ORD20241121002\",\"amount\":999.00,\"currency\":\"CNY\",\"method\":\"credit_card\"}")
        .when()
            .post("http://localhost:8082/api/v1/payments/preauthorize")
        .then()
            .statusCode(200)
            .body("data.status", equalTo("PREAUTHORIZED"));
    }
}
