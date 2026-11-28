package com.deepcommerce.e2e;

import org.junit.jupiter.api.Test;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.*;

class E2EInventoryFlowTest {

    @Test
    void shouldReserveAndReleaseStock() {
        // Reserve
        given()
            .header("Idempotency-Key", java.util.UUID.randomUUID().toString())
            .contentType("application/json")
            .body("{\"sku\":\"SKU001\",\"warehouseCode\":\"WH01\",\"qty\":5,\"orderNo\":\"ORD20241121003\"}")
        .when()
            .post("http://localhost:8083/api/v1/inventory/reserve")
        .then()
            .statusCode(200)
            .body("data.status", equalTo("RESERVED"));

        // Release
        given()
            .header("Idempotency-Key", java.util.UUID.randomUUID().toString())
            .contentType("application/json")
            .body("{\"sku\":\"SKU001\",\"warehouseCode\":\"WH01\",\"qty\":5,\"orderNo\":\"ORD20241121003\"}")
        .when()
            .post("http://localhost:8083/api/v1/inventory/release")
        .then()
            .statusCode(200)
            .body("data.status", equalTo("RELEASED"));
    }
}
