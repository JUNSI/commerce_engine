package com.deepcommerce.saga;

import com.deepcommerce.saga.adapter.web.SagaController;
import com.deepcommerce.saga.application.SagaEngine;
import com.deepcommerce.saga.application.dto.SagaDryRunRequest;
import com.deepcommerce.saga.application.dto.SagaStartRequest;
import com.deepcommerce.saga.domain.SagaStep;
import com.deepcommerce.saga.domain.repository.SagaInstanceRepository;
import com.deepcommerce.saga.domain.repository.SagaStepRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDateTime;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class SagaPlanConsistencyTest {
    @Autowired SagaController controller;
    @Autowired SagaEngine engine;
    @Autowired SagaInstanceRepository instances;
    @Autowired SagaStepRepository steps;

    @Test
    void previewDoesNotPersistAndMatchesRecordedContractActions() {
        var before = instances.count();
        var request = new SagaDryRunRequest();
        request.setType("order-placement");
        request.setPayload(Map.of("orderId", "PLAN-1"));
        var preview = controller.dryRun(request).getData();
        assertThat(preview.getPredictedSteps()).hasSize(6);
        assertThat(preview.getPredictedSteps().get(2).getAction()).isEqualTo("payment.Create");
        assertThat(instances.count()).isEqualTo(before);
        var id = simulate(request.getType());
        var recorded = controller.getSteps(id).getData();
        assertThat(recorded).hasSize(6);
        for (int i = 0; i < recorded.size(); i++) {
            var predicted = preview.getPredictedSteps().get(i);
            assertThat(recorded.get(i).getStepOrder()).isEqualTo(predicted.getStepIndex());
            assertThat(recorded.get(i).getActionType()).isEqualTo(predicted.getAction());
        }
        assertThat(controller.listTypes().getData()).doesNotContain("order-placement");
    }

    @Test
    void builtInPlanStillWorksAndCompletedSimulationCannotBeResumed() {
        var id = simulate("place_order");
        assertThat(controller.getSteps(id).getData()).extracting(SagaStep::getStepName)
                .containsExactly("create_order", "compliance_check", "detection_evaluate",
                        "inventory_reserve", "payment_create", "order_confirm");
        engine.continueSaga(id);
        assertThatThrownBy(() -> engine.resumeSaga(id)).isInstanceOf(IllegalStateException.class);
        assertThat(controller.getSaga(id).getData().getStatus()).isEqualTo("COMPLETED");
        assertThat(controller.getTimeline(id).getData().getEvents()).extracting("type")
                .containsExactlyInAnyOrder("SAGA_STARTED", "SAGA_COMPLETED");
    }

    @Test
    void timelineSortsPersistedStepBoundariesAndRejectsUnknownInstances() {
        var id = simulate("exchange");
        var first = controller.getSteps(id).getData().get(0);
        first.setStartedAt(LocalDateTime.of(2020, 1, 1, 12, 0));
        first.setEndedAt(first.getStartedAt().plusSeconds(1));
        first.setStatus("SUCCESS");
        steps.save(first);
        var timeline = controller.getTimeline(id).getData();
        assertThat(timeline.getSagaId()).isEqualTo(id.toString());
        assertThat(timeline.getEvents()).filteredOn(event -> event.getStepName() != null)
                .extracting("type").containsExactly("STEP_STARTED", "STEP_ENDED");
        assertThatThrownBy(() -> controller.getTimeline(-1L)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void definitionRevisionsAreVisibleToPreviewAndRemovalDisablesLookup() {
        String type = "test-plan-revisions";
        String yaml = """
                type: test-plan-revisions
                steps:
                  - name: Read
                    service: test
                    action: read
                """;
        var request = new SagaDryRunRequest();
        request.setType(type);
        assertThatThrownBy(() -> controller.saveDefinition(type, Map.of("yaml", " ")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> controller.saveDefinition(type, Map.of("yaml", "steps: []")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> controller.getDefinition(type)).isInstanceOf(IllegalArgumentException.class);
        controller.saveDefinition(type, Map.of("yaml", yaml, "user", "author"));
        assertThat(controller.getDefinition(type).getData()).containsEntry("version", 1);
        assertThat(controller.dryRun(request).getData().getRisks()).extracting("step").containsExactly("Read");
        controller.saveDefinition(type, Map.of("yaml", yaml.replace("action: read", "action: lookup")));
        assertThat(controller.getDefinition(type).getData()).containsEntry("version", 2);
        assertThat(controller.listDefinitions().getData()).extracting("sagaType").contains(type);
        assertThat(controller.dryRun(request).getData().getPredictedSteps()).extracting("action")
                .containsExactly("lookup");
        controller.deleteDefinition(type);
        assertThat(controller.listDefinitions().getData()).extracting("sagaType").doesNotContain(type);
        assertThatThrownBy(() -> controller.dryRun(request)).isInstanceOf(IllegalArgumentException.class);
    }

    private Long simulate(String type) {
        var request = new SagaStartRequest();
        request.setType(type);
        request.setPayload(Map.of("orderId", "PLAN-1"));
        request.setDryRun(true);
        var response = controller.startSaga(request).getData();
        assertThat(response).containsEntry("dryRun", true).containsEntry("status", "COMPLETED");
        return (Long) response.get("sagaId");
    }
}
