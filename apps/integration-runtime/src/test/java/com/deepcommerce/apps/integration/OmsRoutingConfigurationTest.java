package com.deepcommerce.apps.integration;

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

    private ApplicationContextRunner context(OmsAdapter adapter) {
        return new ApplicationContextRunner().withUserConfiguration(OmsRoutingConfiguration.class)
                .withBean(OmsConnectorBinding.class, () -> new OmsConnectorBinding(scope, adapter));
    }
}
