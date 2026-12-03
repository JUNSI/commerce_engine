package com.deepcommerce.apps.integration;

import com.deepcommerce.adapterframework.operation.ConnectorFault;
import com.deepcommerce.adapterframework.operation.ExternalOperationResult;
import com.deepcommerce.adapterframework.operation.OmsCommand;
import com.deepcommerce.adapterframework.operation.OmsConnectorBinding;
import com.deepcommerce.adapterframework.operation.OmsOperationRequest;
import com.deepcommerce.adapterframework.operation.OperationScope;
import com.deepcommerce.adapterframework.operation.OperationSource;
import com.deepcommerce.adapterframework.operation.OperationStatus;
import com.deepcommerce.adapterframework.spi.AdapterRegistry;
import com.deepcommerce.adapterframework.spi.OmsAdapter;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class OmsRoutingConfigurationTest {
    private final OperationScope scope = new OperationScope("synthetic-tenant", "configured-oms");
    private final OmsOperationRequest request = new OmsOperationRequest(scope, "synthetic-reference",
            new OmsCommand.Handoff("synthetic-order"));

    @Test
    void configuredFixtureIsOnlyRoutedForItsExactTenantInIsolatedTestConfig() {
        var adapter = mock(OmsAdapter.class);
        when(adapter.vendor()).thenReturn(scope.connectorId());
        when(adapter.source()).thenReturn(OperationSource.FIXTURE);
        when(adapter.operate(request)).thenReturn(new ExternalOperationResult(request, OperationStatus.SUCCEEDED,
                "synthetic-external-id", Instant.EPOCH, OperationSource.FIXTURE, "FIXTURE_RESULT"));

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
                    verify(adapter).operate(request);
                    verify(adapter, never()).operate(otherTenant);
                });
    }

    @Test
    void fixtureBindingPreventsStartupWithProductionProfile() {
        var adapter = mock(OmsAdapter.class);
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
        var adapter = mock(OmsAdapter.class);
        when(adapter.vendor()).thenReturn(scope.connectorId());
        when(adapter.source()).thenReturn(OperationSource.REAL);
        var query = new OmsOperationRequest(scope, "query-reference",
                new OmsCommand.QueryOriginal(request.requestReference(), null));
        var deniedQuery = new OmsOperationRequest(scope, "denied-query",
                new OmsCommand.QueryOriginal(request.requestReference(), null));
        when(adapter.operate(request)).thenThrow(new ConnectorFault(ConnectorFault.Kind.UNAVAILABLE));
        when(adapter.operate(query)).thenThrow(new ConnectorFault(ConnectorFault.Kind.UNAVAILABLE));
        when(adapter.operate(deniedQuery)).thenThrow(new ConnectorFault(ConnectorFault.Kind.MISCONFIGURED));

        context(adapter).run(started -> {
            assertThat(started).hasNotFailed();
            var registry = started.getBean(AdapterRegistry.class);
            assertThat(registry.operateOms(scope.connectorId(), request).status()).isEqualTo(OperationStatus.UNKNOWN);
            assertThat(registry.operateOms(scope.connectorId(), query).status()).isEqualTo(OperationStatus.UNAVAILABLE);
            assertThat(registry.operateOms(scope.connectorId(), deniedQuery).status()).isEqualTo(OperationStatus.MISCONFIGURED);
            verify(adapter).operate(request);
            verify(adapter).operate(query);
            verify(adapter).operate(deniedQuery);
        });
    }

    @Test
    void originalResultMustMatchTheKnownExternalOperationId() {
        var adapter = mock(OmsAdapter.class);
        when(adapter.vendor()).thenReturn(scope.connectorId());
        when(adapter.source()).thenReturn(OperationSource.REAL);
        var query = new OmsOperationRequest(scope, "query-reference",
                new OmsCommand.QueryOriginal(request.requestReference(), "expected-external-id"));
        when(adapter.operate(query)).thenReturn(
                new ExternalOperationResult(query, OperationStatus.SUCCEEDED,
                        "unrelated-external-id", Instant.EPOCH, OperationSource.REAL, "PROVIDER_RESULT"),
                new ExternalOperationResult(query, OperationStatus.SUCCEEDED,
                        "expected-external-id", Instant.EPOCH, OperationSource.REAL, "PROVIDER_RESULT"));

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

    private ApplicationContextRunner context(OmsAdapter adapter) {
        return new ApplicationContextRunner().withUserConfiguration(OmsRoutingConfiguration.class)
                .withBean(OmsConnectorBinding.class, () -> new OmsConnectorBinding(scope, adapter));
    }
}
