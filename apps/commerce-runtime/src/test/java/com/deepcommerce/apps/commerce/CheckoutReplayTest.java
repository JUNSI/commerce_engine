package com.deepcommerce.apps.commerce;

import com.deepcommerce.cart.domain.entity.Cart;
import com.deepcommerce.common.web.idempotency.IdempotencyConflictException;
import com.deepcommerce.common.web.idempotency.Idempotent;
import com.deepcommerce.common.web.idempotency.IdempotentAspect;
import com.deepcommerce.platform.idempotency.IdempotencyRecord;
import com.deepcommerce.platform.idempotency.IdempotencyRecordRepository;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.deepcommerce.platform.result.Result;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.server.ResponseStatusException;

import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;

@Testcontainers
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@DataJpaTest(properties = {"spring.config.name=checkout-replay-test",
        "spring.flyway.enabled=true", "spring.flyway.locations=classpath:db/ce-mysql/commerce",
        "spring.jpa.hibernate.ddl-auto=validate"})
@ContextConfiguration(classes = CheckoutReplayTest.Config.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class CheckoutReplayTest {
    @Container
    static final MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0.29");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", mysql::getJdbcUrl);
        properties.add("spring.datasource.username", mysql::getUsername);
        properties.add("spring.datasource.password", mysql::getPassword);
    }

    @Configuration
    @EntityScan(basePackageClasses = IdempotencyRecord.class)
    @EnableJpaRepositories(basePackageClasses = IdempotencyRecordRepository.class)
    static class Config {}

    record Line(long id, int quantity) {}

    static class Checkout {
        int calls;

        @Idempotent
        public Result<Cart> split(long cartId, Line line, HttpServletRequest request) {
            calls++;
            if (line.quantity() <= 0) throw new IllegalArgumentException("quantity");
            Cart cart = new Cart();
            cart.setId(81L);
            cart.setCartNo("CHECKOUT-81");
            return Result.ok(cart, "original");
        }

        @Idempotent
        public ResponseEntity<List<Line>> lines(Line line) {
            calls++;
            return ResponseEntity.status(201).body(List.of(line));
        }
    }

    @Autowired IdempotencyRecordRepository records;
    @Autowired PlatformTransactionManager transactions;
    private final Checkout target = new Checkout();
    private final Line line = new Line(73, 1);
    private final String key = UUID.randomUUID().toString();
    private final MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/carts/42/split-checkout");
    private final MockHttpServletResponse response = new MockHttpServletResponse();
    private Checkout checkout;

    @BeforeEach
    void setup() {
        request.setUserPrincipal(() -> "operator");
        request.addHeader("Idempotency-Key", key);
        request.addHeader("X-CE-Customer-Id", "buyer");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request, response));
        scope("Tenant", "A");
        var factory = new AspectJProxyFactory(target);
        factory.addAspect(new IdempotentAspect(records, new ObjectMapper().findAndRegisterModules(), transactions));
        checkout = factory.getProxy();
    }

    private void scope(String tenant, String maison) {
        TransactionScopeContext.set(TransactionScope.builder().tenantId(tenant).maisonId(maison)
                .marketId("CN").sellingEntityId("retail").build());
    }

    @AfterEach
    void clear() {
        RequestContextHolder.resetRequestAttributes();
        TransactionScopeContext.clear();
    }

    @Test
    void retryRestoresTheDeclaredCartAndOriginalTraceWithoutExecutingAgain() {
        request.addHeader("Authorization", "Bearer before-refresh");
        var first = checkout.split(42L, line, request);
        request.removeHeader("Authorization");
        request.addHeader("Authorization", "Bearer after-refresh");
        assertThat(response.getHeader("Idempotent-Replay")).isNull();
        var replay = checkout.split(42L, line, request);
        assertThat(replay.getData().getCartNo()).isEqualTo(first.getData().getCartNo());
        assertThat(replay.getData().getId()).isEqualTo(81L);
        assertThat(replay.getTraceId()).isEqualTo("original");
        assertThat(response.getHeader("Idempotent-Replay")).isEqualTo("true");
        assertThat(target.calls).isOne();
    }

    @Test
    void sameKeyCannotChangeQuantityCartOrSubject() {
        checkout.split(42L, line, request);
        assertThatThrownBy(() -> checkout.split(42L, new Line(73, 3), request))
                .isInstanceOf(IdempotencyConflictException.class);
        assertThatThrownBy(() -> checkout.split(43L, line, request)).isInstanceOf(IdempotencyConflictException.class);
        scope("tenant", "A");
        conflict();
        scope("Tenant", "B");
        conflict();
        scope("Tenant", "A");
        request.setUserPrincipal(() -> "other");
        conflict();
        request.setUserPrincipal(() -> "operator");
        request.removeHeader("X-CE-Customer-Id");
        conflict();
        TransactionScopeContext.clear();
        assertThatThrownBy(() -> checkout.split(42L, line, request)).isInstanceOf(ResponseStatusException.class);
        assertThat(response.getHeader("Idempotent-Replay")).isNull();
        assertThat(target.calls).isOne();
    }

    private void conflict() {
        assertThatThrownBy(() -> checkout.split(42L, line, request)).isInstanceOf(IdempotencyConflictException.class);
    }

    @Test
    void responseEntityRetainsStatusAndGenericListType() {
        checkout.lines(line);
        var replay = checkout.lines(line);
        assertThat(replay.getStatusCode().value()).isEqualTo(201);
        assertThat(replay.getBody()).containsExactly(line);
        assertThat(target.calls).isOne();
    }

    @Test
    void failedSplitRollsBackTheReservation() {
        assertThatThrownBy(() -> checkout.split(42L, new Line(73, 0), request))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(records.findByIdempotencyKey(key)).isEmpty();
        checkout.split(42L, line, request);
        assertThat(records.findByIdempotencyKey(key).orElseThrow().getInFlight()).isFalse();
    }
}
