package com.deepcommerce.saga;

import com.deepcommerce.saga.application.SagaDefinitionRegistry;
import com.deepcommerce.saga.application.SagaEngine;
import com.deepcommerce.saga.application.SagaQueryService;
import com.deepcommerce.saga.domain.repository.SagaDefinitionRepository;
import com.deepcommerce.saga.application.dto.SagaStartRequest;
import com.deepcommerce.saga.domain.SagaInstance;
import com.deepcommerce.saga.domain.SagaStatus;
import com.deepcommerce.saga.domain.SagaStep;
import com.deepcommerce.saga.domain.repository.SagaStepRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * R1-404: 5类 Saga dry-run 验证 + 定义与 YAML diff 校验.
 */
@SpringBootTest
@ActiveProfiles("test")
class SagaDryRunTest {

    @Autowired
    private SagaEngine sagaEngine;

    @Autowired
    private SagaStepRepository sagaStepRepository;

    @Autowired
    private SagaDefinitionRegistry registry;

    @Autowired
    private SagaQueryService query;

    @Autowired
    private SagaDefinitionRepository definitions;

    @ParameterizedTest
    @ValueSource(strings = {"order-placement", "ecom-approval", "exchange", "oms-switch", "return-refund"})
    void previewDoesNotAuthorizeLiveExecution(String type) {
        var preview = query.dryRun(type, Map.of());
        assertThat(preview.isCanProceed()).isFalse();
        assertThat(preview.getPredictedSteps()).isNotEmpty();
        assertThat(registry.get(type)).isEmpty();
        assertThat(definitions.existsBySagaType(type)).isFalse();
        var request = new SagaStartRequest();
        request.setType(type);
        request.setPayload(Map.of());
        assertThatThrownBy(() -> sagaEngine.startSaga(request))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("Unknown saga type: " + type);
    }

    @Test
    void liveDefinitionStillTakesPrecedenceAndNonWorkflowYamlIsExcluded() {
        assertThat(query.dryRun("place_order", Map.of()).isCanProceed()).isTrue();
        assertThatThrownBy(() -> query.dryRun("approval-chains", Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldDryRunOrderPlacementSaga() {
        SagaStartRequest request = new SagaStartRequest();
        request.setType("order-placement");
        request.setPayload(Map.of("orderId", "ORD-001"));
        request.setDryRun(true);

        SagaInstance instance = sagaEngine.startSaga(request);

        assertThat(instance.getStatus()).isEqualTo(SagaStatus.COMPLETED.name());
        assertThat(instance.getSagaType()).isEqualTo("order-placement");
        List<SagaStep> steps = sagaStepRepository.findBySagaInstanceIdOrderByStepOrderAsc(instance.getId());
        assertThat(steps).hasSize(6);
        assertThat(steps.get(0).getStepName()).isEqualTo("InventoryReserve");
        assertThat(steps.get(2).getStepName()).isEqualTo("PaymentCreate");
    }

    @Test
    void shouldDryRunEcomApprovalSaga() {
        SagaStartRequest request = new SagaStartRequest();
        request.setType("ecom-approval");
        request.setPayload(Map.of("orderId", "ORD-002"));
        request.setDryRun(true);

        SagaInstance instance = sagaEngine.startSaga(request);

        assertThat(instance.getStatus()).isEqualTo(SagaStatus.COMPLETED.name());
        assertThat(instance.getSagaType()).isEqualTo("ecom-approval");
    }

    @Test
    void shouldDryRunExchangeSaga() {
        SagaStartRequest request = new SagaStartRequest();
        request.setType("exchange");
        request.setPayload(Map.of("orderId", "ORD-003"));
        request.setDryRun(true);

        SagaInstance instance = sagaEngine.startSaga(request);

        assertThat(instance.getStatus()).isEqualTo(SagaStatus.COMPLETED.name());
        assertThat(instance.getSagaType()).isEqualTo("exchange");
    }

    @Test
    void shouldDryRunReturnRefundSaga() {
        SagaStartRequest request = new SagaStartRequest();
        request.setType("return-refund");
        request.setPayload(Map.of("returnId", "RET-001"));
        request.setDryRun(true);

        SagaInstance instance = sagaEngine.startSaga(request);

        assertThat(instance.getStatus()).isEqualTo(SagaStatus.COMPLETED.name());
        assertThat(instance.getSagaType()).isEqualTo("return-refund");
    }

    @Test
    void shouldDryRunOmsSwitchSaga() {
        SagaStartRequest request = new SagaStartRequest();
        request.setType("oms-switch");
        request.setPayload(Map.of("orderId", "ORD-004"));
        request.setDryRun(true);

        SagaInstance instance = sagaEngine.startSaga(request);

        assertThat(instance.getStatus()).isEqualTo(SagaStatus.COMPLETED.name());
        assertThat(instance.getSagaType()).isEqualTo("oms-switch");
    }

    @Test
    void shouldPopulateStepAttributesFromYaml() {
        SagaStartRequest request = new SagaStartRequest();
        request.setType("order-placement");
        request.setPayload(Map.of("orderId", "ORD-005"));
        request.setDryRun(true);

        SagaInstance instance = sagaEngine.startSaga(request);
        List<SagaStep> steps = sagaStepRepository.findBySagaInstanceIdOrderByStepOrderAsc(instance.getId());

        SagaStep riskStep = steps.stream().filter(s -> "RiskComplianceGate".equals(s.getStepName())).findFirst().orElseThrow();
        assertThat(riskStep.getAsync()).isFalse();
        assertThat(riskStep.getCompensateAction()).isNotNull();
        assertThat(riskStep.getOnResultMapping()).isNotNull();
        assertThat(riskStep.getStepTimeout()).isEqualTo("3s");
    }
}
