package com.deepcommerce.saga;

import com.deepcommerce.saga.application.SagaDefinition;
import com.deepcommerce.saga.application.SagaDefinitionGovernanceService;
import com.deepcommerce.saga.application.SagaDefinitionRegistry;
import com.deepcommerce.saga.application.YamlSagaDefinition;
import com.deepcommerce.saga.domain.SagaDefinitionEntity;
import com.deepcommerce.saga.domain.SagaDefinitionVersion;
import com.deepcommerce.saga.domain.SagaInstance;
import com.deepcommerce.saga.domain.repository.SagaDefinitionRepository;
import com.deepcommerce.saga.domain.repository.SagaDefinitionVersionRepository;
import com.deepcommerce.saga.domain.repository.SagaInstanceRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SagaDefinitionGovernanceTest {

    @Autowired MockMvc mockMvc;
    @Autowired SagaDefinitionGovernanceService governanceService;
    @Autowired SagaDefinitionRegistry registry;
    @Autowired SagaDefinitionRepository definitionRepository;
    @Autowired SagaDefinitionVersionRepository versionRepository;
    @Autowired SagaInstanceRepository instanceRepository;
    @Autowired javax.sql.DataSource dataSource;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final ObjectMapper yamlMapper = new ObjectMapper(new YAMLFactory());

    private String json(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @Test
    void emptyStepsAreRejectedWithStructuredErrorAndNothingIsPersisted() throws Exception {
        String yaml = """
            type: gov-empty-steps
            name: Empty Steps
            steps: []
            """;
        mockMvc.perform(post("/api/v1/sagas/definitions/gov-empty-steps")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-User-Id", "creator")
                .content(json(Map.of("yaml", yaml))))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("400"))
            .andExpect(jsonPath("$.data.valid").value(false))
            .andExpect(jsonPath("$.data.errors[0].field").value("steps"))
            .andExpect(jsonPath("$.data.errors[0].code").value("EMPTY_STEPS"));

        assertThat(versionRepository.findBySagaTypeOrderByVersionDesc("gov-empty-steps")).isEmpty();
        assertThat(registry.contains("gov-empty-steps")).isFalse();
    }

    @Test
    void saveDraftDoesNotTouchLiveRegistryAndActivateRollbackFlowWorks() throws Exception {
        // Ensure the classpath baseline is materialized as version 1.
        mockMvc.perform(get("/api/v1/sagas/definitions/place-order"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.sagaType").value("place-order"));
        SagaDefinition baselineRuntime = registry.get("place-order").orElseThrow();
        int baselineSteps = baselineRuntime.getSteps().size();
        SagaDefinitionEntity before = definitionRepository.findBySagaType("place-order").orElseThrow();
        String baselineYaml = before.getYamlContent();

        String draftYaml = """
            type: place-order
            name: Order Placement Draft
            trigger: [order.created]
            key: orderId
            description: Draft description
            version: "2.0"
            steps:
              - id: draft-step
                name: DraftCheck
                type: sync
                service: order-service
                action: CreateDraftOrder
                timeout: 2s
                retry: 0
            """;

        MvcResult saveResult = mockMvc.perform(post("/api/v1/sagas/definitions/place-order")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-User-Id", "creator")
                .content(json(Map.of("yaml", draftYaml))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.status").value("DRAFT"))
            .andExpect(jsonPath("$.data.version").value(2))
            .andExpect(jsonPath("$.data.draft").value(true))
            .andExpect(jsonPath("$.data.sagaName").value("Order Placement Draft"))
            .andExpect(jsonPath("$.data.description").value("Draft description"))
            .andExpect(jsonPath("$.data.triggerEvents").value("order.created"))
            .andExpect(jsonPath("$.data.keyField").value("orderId"))
            .andExpect(jsonPath("$.data.metadataVersion").value("2.0"))
            .andReturn();

        // Live runtime and ACTIVE entity snapshot are completely untouched by draft save.
        assertThat(registry.get("place-order").orElseThrow().getSteps()).hasSize(baselineSteps);
        SagaDefinitionEntity afterDraft = definitionRepository.findBySagaType("place-order").orElseThrow();
        assertThat(afterDraft.getVersion()).isEqualTo(before.getVersion());
        assertThat(afterDraft.getYamlContent()).isEqualTo(baselineYaml);

        // Detail returns the latest draft plus active version metadata; list description is accurate (not null).
        mockMvc.perform(get("/api/v1/sagas/definitions/place-order"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.status").value("DRAFT"))
            .andExpect(jsonPath("$.data.version").value(2))
            .andExpect(jsonPath("$.data.activeVersion").value(1))
            .andExpect(jsonPath("$.data.sagaName").value("Order Placement Draft"))
            .andExpect(jsonPath("$.data.description").value("Draft description"))
            .andExpect(jsonPath("$.data.yamlContent").value(org.hamcrest.Matchers.containsString("DraftCheck")));

        MvcResult listResult = mockMvc.perform(get("/api/v1/sagas/definitions"))
            .andExpect(status().isOk())
            .andReturn();
        JsonNode list = objectMapper.readTree(listResult.getResponse().getContentAsString()).path("data");
        JsonNode placeOrder = null;
        for (JsonNode row : list) {
            if ("place-order".equals(row.path("sagaType").asText())) placeOrder = row;
        }
        assertThat(placeOrder).isNotNull();
        assertThat(placeOrder.path("sagaName").asText()).isEqualTo("Order Placement Draft");
        assertThat(placeOrder.path("description").asText()).isEqualTo("Draft description");
        assertThat(placeOrder.path("version").asInt()).isEqualTo(2);
        assertThat(placeOrder.path("activeVersion").asInt()).isEqualTo(1);
        assertThat(placeOrder.path("status").asText()).isEqualTo("DRAFT");

        // Validation transitions DRAFT -> VALIDATED.
        mockMvc.perform(post("/api/v1/sagas/definitions/place-order/validate")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-User-Id", "validator")
                .content("{}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.valid").value(true))
            .andExpect(jsonPath("$.data.status").value("VALIDATED"));

        // Creator cannot self-approve (SoD).
        mockMvc.perform(post("/api/v1/sagas/definitions/place-order/approve")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-User-Id", "creator")
                .content(json(Map.of("comment", "self approve"))))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("403"))
            .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("Separation of duties")));

        // Independent approver succeeds.
        mockMvc.perform(post("/api/v1/sagas/definitions/place-order/approve")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-User-Id", "approver")
                .content(json(Map.of("comment", "reviewed"))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.status").value("APPROVED"))
            .andExpect(jsonPath("$.data.approvedBy").value("approver"));

        // Dry-run / prepare reuse the draft snapshot without touching live runtime.
        mockMvc.perform(post("/api/v1/sagas/definitions/place-order/dry-run")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("payload", Map.of("orderId", "ORD-1")))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.version").value(2))
            .andExpect(jsonPath("$.data.canProceed").value(true))
            .andExpect(jsonPath("$.data.predictedSteps.length()").value(1));

        mockMvc.perform(post("/api/v1/sagas/definitions/place-order/prepare")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-User-Id", "approver")
                .content("{}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.status").value("PREPARED"))
            .andExpect(jsonPath("$.data.prepared").value(true))
            .andExpect(jsonPath("$.data.activeVersion").value(1));
        assertThat(registry.get("place-order").orElseThrow().getSteps()).hasSize(baselineSteps);

        // Activate switches runtime atomically and supersedes the old active version.
        mockMvc.perform(post("/api/v1/sagas/definitions/place-order/activate")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-User-Id", "activator")
                .content("{}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.status").value("ACTIVE"))
            .andExpect(jsonPath("$.data.version").value(2))
            .andExpect(jsonPath("$.data.previousActiveVersion").value(1));
        SagaDefinition activeRuntime = registry.get("place-order").orElseThrow();
        assertThat(activeRuntime.getSteps()).hasSize(1);
        assertThat(activeRuntime.getSteps().get(0).getName()).isEqualTo("DraftCheck");
        SagaDefinitionVersion v1 = versionRepository.findBySagaTypeAndVersion("place-order", 1).orElseThrow();
        assertThat(v1.getStatus()).isEqualTo("SUPERSEDED");
        SagaDefinitionVersion v2 = versionRepository.findBySagaTypeAndVersion("place-order", 2).orElseThrow();
        assertThat(v2.getStatus()).isEqualTo("ACTIVE");
        assertThat(definitionRepository.findBySagaType("place-order").orElseThrow().getVersion()).isEqualTo(2);

        // Rollback creates a new version cloned from v1 and restores runtime content.
        mockMvc.perform(post("/api/v1/sagas/definitions/place-order/rollback")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-User-Id", "rollback-actor")
                .content("{}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.status").value("ACTIVE"))
            .andExpect(jsonPath("$.data.version").value(3))
            .andExpect(jsonPath("$.data.rolledBackToVersion").value(1))
            .andExpect(jsonPath("$.data.rollbackOfVersion").value(1))
            .andExpect(jsonPath("$.data.previousActiveVersion").value(2));
        assertThat(registry.get("place-order").orElseThrow().getSteps()).hasSize(baselineSteps);

        // Version history is exposed for rollback/audit UI.
        mockMvc.perform(get("/api/v1/sagas/definitions/place-order/versions"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.length()").value(3));
    }

    @Test
    void validationReportsDuplicateIdsUnknownServiceBadTimeoutRetryAndBranchTargets() throws Exception {
        String yaml = """
            type: gov-invalid
            name: Invalid
            steps:
              - id: s1
                name: first
                service: unknown-service
                action: nope
                timeout: 5x
                retry: -1
              - id: s1
                name: second
                service: order-service
                action: CreateDraftOrder
                on_result:
                  PASS: goto:missing-target
            """;
        mockMvc.perform(post("/api/v1/sagas/definitions/gov-invalid/validate")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("yaml", yaml))))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.data.valid").value(false));

        MvcResult result = mockMvc.perform(post("/api/v1/sagas/definitions/gov-invalid")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("yaml", yaml))))
            .andExpect(status().isBadRequest())
            .andReturn();
        JsonNode errors = objectMapper.readTree(result.getResponse().getContentAsString())
            .path("data").path("errors");
        List<String> codes = errors.findValuesAsText("code");
        assertThat(codes).contains("UNKNOWN_SERVICE", "INVALID_TIMEOUT", "INVALID_RETRY",
            "DUPLICATE_STEP_ID", "INVALID_BRANCH_TARGET");
    }

    @Test
    void validationDetectsCyclesAndUnreachableSteps() throws Exception {
        String yaml = """
            type: gov-cycle
            name: Cycle
            steps:
              - id: a
                name: A
                service: order-service
                action: CreateDraftOrder
              - id: b
                name: B
                service: order-service
                action: CreateDraftOrder
                on_result:
                  PASS: a
              - id: c
                name: C
                service: order-service
                action: CreateDraftOrder
            """;
        MvcResult result = mockMvc.perform(post("/api/v1/sagas/definitions/gov-cycle")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("yaml", yaml))))
            .andExpect(status().isBadRequest())
            .andReturn();
        JsonNode errors = objectMapper.readTree(result.getResponse().getContentAsString())
            .path("data").path("errors");
        List<String> codes = errors.findValuesAsText("code");
        assertThat(codes).contains("CYCLE_DETECTED", "UNREACHABLE_STEP");
        assertThat(registry.contains("gov-cycle")).isFalse();
    }

    @Test
    void missingDefinitionReturns404Never200EmptyObject() throws Exception {
        mockMvc.perform(get("/api/v1/sagas/definitions/definitely-not-a-saga"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("404"))
            .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("not found")));
        mockMvc.perform(delete("/api/v1/sagas/definitions/definitely-not-a-saga"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("404"));
        mockMvc.perform(post("/api/v1/sagas/definitions/definitely-not-a-saga/approve")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-User-Id", "approver")
                .content("{}"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("404"));
    }

    @Test
    void deactivateRefusesWithActiveInstancesThenRestoresBaselineWhenSafe() throws Exception {
        String type = "gov-deactivate-" + UUID.randomUUID().toString().substring(0, 8);

        // Register a classpath-style baseline so deactivation can preserve runtime behavior.
        String baselineYaml = """
            type: %s
            name: Baseline
            steps:
              - name: BaselineStep
                type: sync
                service: order-service
                action: CreateDraftOrder
            """.formatted(type);
        YamlSagaDefinition baselineDef = yamlMapper.readValue(baselineYaml, YamlSagaDefinition.class);
        baselineDef.setEffectiveType(type);
        registry.registerBaseline(baselineDef);

        String v1Yaml = """
            type: %s
            name: Managed v1
            trigger: [order.created]
            key: orderId
            description: managed
            steps:
              - name: ManagedStep
                type: sync
                service: order-service
                action: CreateDraftOrder
            """.formatted(type);
        governanceService.saveDraft(type, v1Yaml, Map.of(), "creator");
        governanceService.validateVersion(type, null, "validator");
        governanceService.approve(type, null, "approver", "ok");
        governanceService.prepare(type, null, "preparer", Map.of());
        governanceService.activate(type, null, "activator");
        assertThat(registry.get(type).orElseThrow().getSteps().get(0).getName()).isEqualTo("ManagedStep");

        SagaInstance running = new SagaInstance();
        running.setSagaType(type);
        running.setSagaKey(type + "-key");
        running.setStatus("IN_PROGRESS");
        running.setTotalSteps(1);
        running = instanceRepository.save(running);
        Long instanceId = running.getId();

        mockMvc.perform(delete("/api/v1/sagas/definitions/" + type).header("X-User-Id", "operator"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("409"))
            .andExpect(jsonPath("$.data.activeInstanceCount").value(1))
            .andExpect(jsonPath("$.data.sagaType").value(type));
        // Runtime must remain untouched after refusal.
        assertThat(registry.get(type).orElseThrow().getSteps().get(0).getName()).isEqualTo("ManagedStep");

        SagaInstance finished = instanceRepository.findById(instanceId).orElseThrow();
        finished.setStatus("COMPLETED");
        instanceRepository.save(finished);

        mockMvc.perform(delete("/api/v1/sagas/definitions/" + type).header("X-User-Id", "operator"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.status").value("DEACTIVATED"))
            .andExpect(jsonPath("$.data.restored").value("CLASSPATH_BASELINE"))
            .andExpect(jsonPath("$.data.active").value(true));
        assertThat(registry.get(type).orElseThrow().getSteps().get(0).getName()).isEqualTo("BaselineStep");
        assertThat(registry.contains(type)).isTrue();
    }

    @Test
    void migrationScriptIsIdempotentOnH2() {
        org.springframework.jdbc.datasource.init.ResourceDatabasePopulator populator =
            new org.springframework.jdbc.datasource.init.ResourceDatabasePopulator(
                new org.springframework.core.io.ClassPathResource("db/migration/V6__saga_definition_versions.sql"));
        org.springframework.jdbc.datasource.init.DatabasePopulatorUtils.execute(populator, dataSource);
        org.springframework.jdbc.datasource.init.DatabasePopulatorUtils.execute(populator, dataSource);
    }
}
