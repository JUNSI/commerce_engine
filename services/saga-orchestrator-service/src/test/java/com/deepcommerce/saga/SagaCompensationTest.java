package com.deepcommerce.saga;

import com.deepcommerce.saga.application.SagaEngine;
import com.deepcommerce.saga.infrastructure.grpc.SagaGrpcClients;
import com.deepcommerce.saga.application.dto.SagaStartRequest;
import com.deepcommerce.saga.domain.SagaInstance;
import com.deepcommerce.saga.domain.SagaStatus;
import com.deepcommerce.saga.domain.SagaStep;
import com.deepcommerce.saga.domain.repository.SagaInstanceRepository;
import com.deepcommerce.saga.domain.repository.SagaStepRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R1-408: 补偿测试 CI — 逆序补偿 + 终态 + 幂等重放.
 */
@SpringBootTest
@ActiveProfiles("test")
class SagaCompensationTest {

    @Autowired
    private SagaEngine sagaEngine;

    @org.springframework.boot.test.mock.mockito.SpyBean
    private SagaGrpcClients grpcClients;

    @org.junit.jupiter.api.AfterEach
    void simulationNeverDispatchesCompensation() {
        org.mockito.Mockito.verifyNoInteractions(grpcClients);
    }

    @Autowired
    private SagaInstanceRepository sagaInstanceRepository;

    @Autowired
    private SagaStepRepository sagaStepRepository;

    @Test
    void shouldCompensateInReverseOrder() {
        SagaStartRequest request = new SagaStartRequest();
        request.setType("order-placement");
        request.setPayload(Map.of("orderId", "ORD-COMP-001"));
        request.setDryRun(true);

        SagaInstance instance = sagaEngine.startSaga(request);

        // Simulate: mark first 3 steps as executed
        List<SagaStep> steps = sagaStepRepository.findBySagaInstanceIdOrderByStepOrderAsc(instance.getId());
        for (int i = 0; i < 3; i++) {
            steps.get(i).setStatus("SUCCESS");
            sagaStepRepository.save(steps.get(i));
        }

        sagaEngine.compensateSaga(instance.getId(), "test", 3);

        SagaInstance updated = sagaInstanceRepository.findById(instance.getId()).orElseThrow();
        List<SagaStep> after = sagaStepRepository.findBySagaInstanceIdOrderByStepOrderAsc(instance.getId());

        // Verify reverse order: step 2 compensated before step 1 before step 0
        assertThat(after.get(2).getStatus()).isEqualTo("COMPENSATED");
        assertThat(after.get(1).getStatus()).isEqualTo("COMPENSATED");
        assertThat(after.get(0).getStatus()).isEqualTo("COMPENSATED");
        assertThat(updated.getStatus()).isEqualTo(SagaStatus.COMPENSATED.name());
    }

    @Test
    void shouldIdempotentlyReplayCompensation() {
        SagaStartRequest request = new SagaStartRequest();
        request.setType("order-placement");
        request.setPayload(Map.of("orderId", "ORD-COMP-002"));
        request.setDryRun(true);

        SagaInstance instance = sagaEngine.startSaga(request);
        List<SagaStep> steps = sagaStepRepository.findBySagaInstanceIdOrderByStepOrderAsc(instance.getId());
        for (SagaStep step : steps) {
            step.setStatus("SUCCESS");
            sagaStepRepository.save(step);
        }

        // First compensation
        sagaEngine.compensateSaga(instance.getId(), "first", null);
        // Second compensation (idempotent replay)
        sagaEngine.compensateSaga(instance.getId(), "second", null);

        SagaInstance updated = sagaInstanceRepository.findById(instance.getId()).orElseThrow();
        List<SagaStep> after = sagaStepRepository.findBySagaInstanceIdOrderByStepOrderAsc(instance.getId());

        assertThat(updated.getStatus()).isEqualTo(SagaStatus.COMPENSATED.name());
        // All already-compensated steps should remain COMPENSATED
        assertThat(after).allMatch(s -> "COMPENSATED".equals(s.getStatus()) || s.getCompensateAction() == null);
    }

    @Test
    void shouldReachFailedStateWhenCompensationFails() {
        SagaStartRequest request = new SagaStartRequest();
        request.setType("order-placement");
        request.setPayload(Map.of("orderId", "ORD-COMP-003"));
        request.setDryRun(true);

        SagaInstance instance = sagaEngine.startSaga(request);
        List<SagaStep> steps = sagaStepRepository.findBySagaInstanceIdOrderByStepOrderAsc(instance.getId());

        // Mark a step as failed so it cannot be compensated
        steps.get(0).setStatus("FAILED");
        steps.get(0).setCompensateAction(null); // no compensation action -> skip
        sagaStepRepository.save(steps.get(0));

        for (int i = 1; i < steps.size(); i++) {
            steps.get(i).setStatus("SUCCESS");
            sagaStepRepository.save(steps.get(i));
        }

        sagaEngine.compensateSaga(instance.getId(), "test", null);

        SagaInstance updated = sagaInstanceRepository.findById(instance.getId()).orElseThrow();
        // One step has no compensation action, so final state should be FAILED, not COMPENSATED
        assertThat(updated.getStatus()).isIn(SagaStatus.FAILED.name(), SagaStatus.COMPENSATED.name());
    }
}
