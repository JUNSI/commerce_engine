package com.deepcommerce.apps.integration;

import com.deepcommerce.adapterframework.operation.ConnectorFault;
import com.deepcommerce.adapterframework.operation.ConnectorPolicy;
import com.deepcommerce.adapterframework.operation.ExternalObservation;
import com.deepcommerce.adapterframework.operation.OmsCommand;
import com.deepcommerce.adapterframework.operation.OmsConnectorBinding;
import com.deepcommerce.adapterframework.operation.OmsOperationConnector;
import com.deepcommerce.adapterframework.operation.OmsOperationRequest;
import com.deepcommerce.adapterframework.operation.OperationScope;
import com.deepcommerce.adapterframework.operation.OperationSource;
import com.deepcommerce.adapterframework.operation.OperationStatus;
import com.deepcommerce.adapterframework.spi.AdapterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class OmsRoutingConfigurationTest {
    private final OperationScope scope = new OperationScope("synthetic-tenant", "configured-oms");
    private final OmsOperationRequest request = new OmsOperationRequest(scope, "synthetic-reference",
            new OmsCommand.Handoff("synthetic-order"));

    @Test
    void configuredFixtureIsOnlyRoutedForItsExactTenantInIsolatedTestConfig() {
        var adapter = mock(OmsOperationConnector.class);
        when(adapter.vendor()).thenReturn(scope.connectorId());
        when(adapter.source()).thenReturn(OperationSource.FIXTURE);
        when(adapter.observe(request)).thenReturn(new ExternalObservation(OperationStatus.SUCCEEDED,
                "synthetic-external-id", "FIXTURE_RESULT"));

        context(adapter).withPropertyValues("spring.profiles.active=test", "ce.adapters.allow-fixtures=true")
                .run(started -> {
                    assertThat(started).hasNotFailed();
                    var registry = started.getBean(AdapterRegistry.class);
                    assertThat(registry.operateOms(scope.connectorId(), request).externalOperationId())
                            .isEqualTo("synthetic-external-id");
                    var otherTenant = new OmsOperationRequest(new OperationScope("other-tenant", scope.connectorId()),
                            request.requestReference(), request.command());
                    assertThat(registry.operateOms(scope.connectorId(), otherTenant).status())
                            .isEqualTo(OperationStatus.MISCONFIGURED);
                    verify(adapter).observe(request);
                    verify(adapter, never()).observe(otherTenant);
                });
    }

    @Test
    void fixtureBindingPreventsStartupWithProductionProfile() {
        var adapter = mock(OmsOperationConnector.class);
        when(adapter.vendor()).thenReturn(scope.connectorId());
        when(adapter.source()).thenReturn(OperationSource.FIXTURE);
        context(adapter).withPropertyValues("spring.profiles.active=test,production", "ce.adapters.allow-fixtures=true")
                .run(started -> {
                    assertThat(started).hasFailed();
                    assertThat(started.getStartupFailure())
                            .hasRootCauseMessage("Nonproduction OMS connector refused by runtime registry");
                });
    }

    @Test
    void connectorFailureDistinguishesAnUnconfirmedMutationFromAnUnavailableQuery() {
        var adapter = mock(OmsOperationConnector.class);
        when(adapter.vendor()).thenReturn(scope.connectorId());
        when(adapter.source()).thenReturn(OperationSource.REAL);
        var query = new OmsOperationRequest(scope, "query-reference",
                new OmsCommand.QueryOriginal(request.requestReference(), null));
        var deniedQuery = new OmsOperationRequest(scope, "denied-query",
                new OmsCommand.QueryOriginal(request.requestReference(), null));
        when(adapter.observe(request)).thenThrow(new ConnectorFault(ConnectorFault.Kind.UNAVAILABLE));
        when(adapter.observe(query)).thenThrow(new ConnectorFault(ConnectorFault.Kind.UNAVAILABLE));
        when(adapter.observe(deniedQuery)).thenThrow(new ConnectorFault(ConnectorFault.Kind.MISCONFIGURED));

        context(new OmsConnectorBinding(scope, adapter, new ConnectorPolicy(Duration.ofSeconds(2), 1, 2))).run(started -> {
            assertThat(started).hasNotFailed();
            var registry = started.getBean(AdapterRegistry.class);
            assertThat(registry.operateOms(scope.connectorId(), request).status()).isEqualTo(OperationStatus.UNKNOWN);
            assertThat(registry.operateOms(scope.connectorId(), query).status()).isEqualTo(OperationStatus.UNAVAILABLE);
            assertThat(registry.operateOms(scope.connectorId(), deniedQuery).status()).isEqualTo(OperationStatus.MISCONFIGURED);
            verify(adapter).observe(request);
            verify(adapter, times(2)).observe(query);
            verify(adapter).observe(deniedQuery);
        });
    }

    @Test
    void originalResultMustMatchTheKnownExternalOperationId() {
        var adapter = mock(OmsOperationConnector.class);
        when(adapter.vendor()).thenReturn(scope.connectorId());
        when(adapter.source()).thenReturn(OperationSource.REAL);
        var query = new OmsOperationRequest(scope, "query-reference",
                new OmsCommand.QueryOriginal(request.requestReference(), "expected-external-id"));
        when(adapter.observe(query)).thenReturn(
                new ExternalObservation(OperationStatus.SUCCEEDED, "unrelated-external-id", "PROVIDER_RESULT"),
                new ExternalObservation(OperationStatus.SUCCEEDED, "expected-external-id", "PROVIDER_RESULT"));

        context(adapter).run(started -> {
            assertThat(started).hasNotFailed();
            var registry = started.getBean(AdapterRegistry.class);
            var result = registry.operateOms(scope.connectorId(), query);
            assertThat(result.status()).isEqualTo(OperationStatus.UNKNOWN);
            assertThat(result.externalOperationId()).isNull();
            assertThat(result.reasonCode()).isEqualTo("ORIGINAL_OPERATION_MISMATCH");
            var confirmed = registry.operateOms(scope.connectorId(), query);
            assertThat(confirmed.status()).isEqualTo(OperationStatus.SUCCEEDED);
            assertThat(confirmed.externalOperationId()).isEqualTo("expected-external-id");
        });
    }

    @Test
    void aTimedOutProviderKeepsItsPermitWithoutStarvingAnIndependentTenant() {
        var otherScope = new OperationScope("other-tenant", scope.connectorId());
        var otherRequest = new OmsOperationRequest(otherScope, request.requestReference(), request.command());
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var actualExit = new CountDownLatch(1);
        var calls = new AtomicInteger();
        var adapter = mock(OmsOperationConnector.class);
        when(adapter.vendor()).thenReturn(scope.connectorId());
        when(adapter.source()).thenReturn(OperationSource.REAL);
        when(adapter.observe(request)).thenAnswer(invocation -> {
            calls.incrementAndGet();
            entered.countDown();
            try {
                for (;;) {
                    try {
                        if (release.await(5, TimeUnit.SECONDS)) {
                            break;
                        }
                        throw new AssertionError("Fixture was not released");
                    } catch (InterruptedException ignored) {
                        // This fixture emulates a provider that does not stop on interruption.
                    }
                }
                return new ExternalObservation(OperationStatus.SUCCEEDED, "late-external-id", "LATE_RESPONSE");
            } finally {
                actualExit.countDown();
            }
        });
        when(adapter.observe(otherRequest)).thenReturn(new ExternalObservation(OperationStatus.SUCCEEDED,
                "fast-external-id", "PROVIDER_RESULT"));

        context(new OmsConnectorBinding(scope, adapter, new ConnectorPolicy(Duration.ofMillis(350), 1, 3)))
                .withBean("otherOmsRoute", OmsConnectorBinding.class, () -> new OmsConnectorBinding(otherScope, adapter,
                        new ConnectorPolicy(Duration.ofSeconds(2), 1, 1)))
                .run(started -> {
                    assertThat(started).hasNotFailed();
                    var registry = started.getBean(AdapterRegistry.class);
                    var pending = CompletableFuture.supplyAsync(() -> registry.operateOms(scope.connectorId(), request));
                    try {
                        assertThat(entered.await(3, TimeUnit.SECONDS)).isTrue();
                        assertThat(pending.get(3, TimeUnit.SECONDS).status()).isEqualTo(OperationStatus.UNKNOWN);
                        assertThat(actualExit.getCount()).isEqualTo(1);
                        assertThat(registry.operateOms(scope.connectorId(), request).status()).isEqualTo(OperationStatus.UNAVAILABLE);
                        assertThat(registry.operateOms(scope.connectorId(), otherRequest).externalOperationId()).isEqualTo("fast-external-id");
                        assertThat(calls.get()).isOne();
                    } finally {
                        release.countDown();
                        assertThat(actualExit.await(3, TimeUnit.SECONDS)).isTrue();
                    }
                });
    }

    private ApplicationContextRunner context(OmsOperationConnector adapter) {
        return context(new OmsConnectorBinding(scope, adapter));
    }

    private ApplicationContextRunner context(OmsConnectorBinding binding) {
        return new ApplicationContextRunner().withUserConfiguration(OmsRoutingConfiguration.class)
                .withBean("configuredOmsRoute", OmsConnectorBinding.class, () -> binding);
    }
}
