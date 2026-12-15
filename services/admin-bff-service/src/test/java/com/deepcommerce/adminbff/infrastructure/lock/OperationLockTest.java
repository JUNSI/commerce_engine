package com.deepcommerce.adminbff.infrastructure.lock;

import com.deepcommerce.adminbff.infrastructure.security.AllowedActionsBuilder;
import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.*;

@Testcontainers
class OperationLockTest {
    @Container
    static final GenericContainer<?> redis = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);
    static LettuceConnectionFactory connection;
    static StringRedisTemplate template;
    static OperationLockService locks;
    static Commands commands;
    private static final String KEY = "op:lock:ORDER:41";

    static class Commands {
        @PostMapping
        public void confirmOrder(Long id, Runnable action) {
            action.run();
        }
    }

    @BeforeAll
    static void start() {
        connection = new LettuceConnectionFactory(redis.getHost(), redis.getMappedPort(6379));
        connection.afterPropertiesSet();
        template = new StringRedisTemplate(connection);
        locks = new OperationLockService(template);
        var factory = new AspectJProxyFactory(new Commands());
        factory.addAspect(new OperationLockAspect(locks));
        commands = factory.getProxy();
    }

    @AfterAll
    static void stop() {
        if (connection != null) connection.destroy();
    }

    private static void signIn(String id) {
        UserContext.set(UserContext.builder().userId(id).roles(Set.of("ops")).build());
    }

    @AfterEach
    void clean() {
        UserContext.clear();
        template.delete(KEY);
    }

    @ParameterizedTest
    @ValueSource(strings = {"first", "second"})
    void overlappingRequestCannotRunOrReleaseHeldLock(String contender) throws Exception {
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var calls = new AtomicInteger();
        var executor = Executors.newSingleThreadExecutor();
        var first = executor.submit(() -> {
            signIn("first");
            try {
                commands.confirmOrder(41L, () -> {
                    entered.countDown();
                    try {
                        assertThat(release.await(10, TimeUnit.SECONDS)).isTrue();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new AssertionError(e);
                    }
                });
            } finally {
                UserContext.clear();
            }
        });
        try {
            assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
            String held = template.opsForValue().get(KEY);
            assertThat(held).isNotBlank();
            signIn(contender);
            assertThatThrownBy(() -> commands.confirmOrder(41L, calls::incrementAndGet))
                    .isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
                        assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                        assertThat(ex.getMessage()).doesNotContain("first");
                    });
            assertThat(calls.get()).isZero();
            assertThat(template.opsForValue().get(KEY)).isEqualTo(held);
            assertThat(new AllowedActionsBuilder(locks).build("ORDER", "41", List.of("view", "handle")))
                    .containsExactly("view");
            commands.confirmOrder(42L, calls::incrementAndGet);
            assertThat(calls.get()).isOne();
        } finally {
            release.countDown();
            executor.shutdown();
            first.get(5, TimeUnit.SECONDS);
        }
        assertThat(locks.isLocked("ORDER", "41")).isFalse();
    }

    @Test
    void oldRequestCannotDeleteAReplacementEvenForSameOperator() {
        signIn("first");
        commands.confirmOrder(41L, () -> {
            assertThat(template.getExpire(KEY)).isPositive();
            assertThat(template.expire(KEY, Duration.ZERO)).isTrue();
            assertThat(template.opsForValue().setIfAbsent(KEY, "first:replacement", Duration.ofMinutes(1))).isTrue();
        });
        assertThat(template.opsForValue().get(KEY)).isEqualTo("first:replacement");
    }

    @Test
    void failedCommandReleasesOnlyItsOwnLockAndCanBeRetried() {
        signIn("first");
        var failure = new IllegalStateException("fixture");
        assertThatThrownBy(() -> commands.confirmOrder(41L, () -> { throw failure; })).isSameAs(failure);
        assertThat(locks.isLocked("ORDER", "41")).isFalse();
        commands.confirmOrder(41L, () -> assertThat(locks.isLocked("ORDER", "41")).isTrue());
        assertThat(locks.isLocked("ORDER", "41")).isFalse();
    }

    @Test
    void missingIdentityCannotAcquire() {
        UserContext.clear();
        assertThatThrownBy(() -> commands.confirmOrder(41L, () -> fail("command ran")))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED));
        assertThat(locks.isLocked("ORDER", "41")).isFalse();
    }
}
