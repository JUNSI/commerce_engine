package com.deepcommerce.e2e;

import org.junit.jupiter.api.Test;
import static io.restassured.RestAssured.when;
import static org.hamcrest.Matchers.equalTo;

class E2EHealthCheckTest {

    @Test
    void orderServiceShouldBeHealthy() {
        when()
            .get("http://localhost:8081/actuator/health")
        .then()
            .statusCode(200)
            .body("status", equalTo("UP"));
    }
}
