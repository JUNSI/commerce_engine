package com.deepcommerce.adapterframework.operation;

import com.deepcommerce.adapterframework.spi.AdapterRegistry;
import com.deepcommerce.adapterframework.spi.OmsAdapter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.mock.env.MockEnvironment;
import static org.junit.jupiter.api.Assertions.*;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

class ConnectorSourceGuardTest {
    @SpringBootConfiguration(proxyBeanMethods = false)
    @Import(AdapterRegistry.class)
    static class FixtureAssembly {
        @Bean InitializingBean installFixture(AdapterRegistry registry) {
            return () -> registry.registerOms(fixture());
        }
    }

    static OmsAdapter fixture() {
        return new ReferenceOnlyAdapter(OperationSource.SIMULATED);
    }

    static class ReferenceOnlyAdapter implements OmsAdapter {
        final OperationSource source;
        final AtomicInteger legacyCalls = new AtomicInteger();
        ReferenceOnlyAdapter(OperationSource source) { this.source = source; }
        @Override public String vendor() { return "synthetic-oms"; }
        @Override public OperationSource source() { return source; }
        String unsupported() { legacyCalls.incrementAndGet(); throw new UnsupportedOperationException("No provider contract configured"); }
        @Override public String handoff(Map<String, Object> order) { return unsupported(); }
        @Override public String cancel(String order) { return unsupported(); }
        @Override public String queryStatus(String order) { return unsupported(); }
        @Override public String allocate(String order) { return unsupported(); }
        @Override public String ship(String order, String tracking) { return unsupported(); }
        @Override public String returnOrder(String order, String reason) { return unsupported(); }
        @Override public String health() { return "NOT_CONFIGURED"; }
    }

    @Test
    void normalSpringStartupRefusesFixtureEvenWithOptInInProductionOrMixedProfiles() {
        for (String[] profiles : new String[][]{{"prod"}, {"prod", "test"}, {}}) {
            var failure = assertThrows(Exception.class, () -> new SpringApplicationBuilder(FixtureAssembly.class)
                    .web(WebApplicationType.NONE).profiles(profiles)
                    .properties("ce.adapters.allow-fixtures=true", "spring.main.banner-mode=off").run().close());
            Throwable cause = failure;
            while (cause.getCause() != null) cause = cause.getCause();
            assertEquals("Nonproduction OMS connector refused by runtime registry", cause.getMessage());
        }
    }

    @Test
    void fixtureRequiresBothExplicitTestProfileAndOptInAndCannotReplaceRealRegistration() {
        var env = new MockEnvironment();
        env.setActiveProfiles("test");
        var registry = new AdapterRegistry(env);
        assertThrows(IllegalStateException.class, () -> registry.registerOms(fixture()));
        env.setProperty("ce.adapters.allow-fixtures", "true");
        registry.registerOms(fixture());
        assertEquals(OperationSource.SIMULATED, registry.getOms("synthetic-oms").source());
    }

    @Test
    void productionExecutorPreservesRealAndCacheProvenanceAndUnsupportedLegacyAdapterFailsClosed() {
        try (var executor = new ScopedOperationExecutor()) {
            for (var source : new OperationSource[]{OperationSource.REAL, OperationSource.CACHE}) {
                var result = executor.execute(ScopedOperationExecutorTest.mutation("tenant-a", "oms-a"), source, ScopedOperationExecutorTest::success);
                assertEquals(source, result.source());
                assertEquals(OperationStatus.SUCCEEDED, result.status());
            }
        }
        var legacy = new ReferenceOnlyAdapter(OperationSource.REAL);
        var result = legacy.operate(ScopedOperationExecutorTest.mutation("tenant-a", "oms-a"));
        assertEquals(OperationStatus.MISCONFIGURED, result.status());
        assertEquals(0, legacy.legacyCalls.get());
    }
}
