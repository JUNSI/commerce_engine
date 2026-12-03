package com.deepcommerce.order;

import com.deepcommerce.order.domain.repository.OrderRepository;
import com.deepcommerce.platform.AbstractIntegrationTest;
import com.deepcommerce.platform.outbox.OutboxCreationFacts;
import com.deepcommerce.platform.outbox.OutboxCreationFactsProvider;
import com.deepcommerce.platform.trace.TraceContext;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;

import java.time.Duration;

/** Legacy Order runtime with fresh disposable dependencies for each test class. */
@TestPropertySource(properties = {
        "ce.migrations.enabled=true",
        "ce.migrations.owner=order-service",
        "grpc.server.port=-1"
})
@Import(LegacyOrderRuntimeFixture.SyntheticOutboxFacts.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
abstract class LegacyOrderRuntimeFixture extends AbstractIntegrationTest {
    static final String FIXTURE_TENANT = "synthetic-order-tenant";
    static final String FIXTURE_RELEASE = "synthetic-order-release";

    @Container
    private static final GenericContainer<?> elasticsearch = new GenericContainer<>("elasticsearch:8.11.0")
            .withEnv("discovery.type", "single-node")
            .withEnv("xpack.security.enabled", "false")
            .withEnv("node.store.allow_mmap", "false")
            .withEnv("ES_JAVA_OPTS", "-Xms512m -Xmx512m")
            .withExposedPorts(9200)
            .waitingFor(Wait.forHttp("/_cluster/health?wait_for_status=yellow").forStatusCode(200))
            .withStartupTimeout(Duration.ofMinutes(2));

    @DynamicPropertySource
    static void configureSearch(DynamicPropertyRegistry registry) {
        registry.add("spring.elasticsearch.uris",
                () -> "http://" + elasticsearch.getHost() + ":" + elasticsearch.getMappedPort(9200));
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class SyntheticOutboxFacts {
        @Bean
        OutboxCreationFactsProvider orderTestFacts(OrderRepository orders) {
            return (aggregate, orderNo) -> {
                if (!"order".equals(aggregate)) {
                    throw new IllegalArgumentException("Order fixture received a different aggregate type");
                }
                var order = orders.findByOrderNo(orderNo).orElseThrow();
                return new OutboxCreationFacts(FIXTURE_TENANT, "order-service", order.getVersion(),
                        TraceContext.getOrCreate(), FIXTURE_RELEASE, null, order.getChannel(), null, null);
            };
        }
    }
}
