package com.deepcommerce.saga.application;

import com.deepcommerce.saga.domain.SagaStep;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

public interface SagaDefinition {
    String getType();
    List<StepDef> getSteps();
    List<SagaStep> buildSteps(Map<String, Object> payload);

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown = true)
    class StepDef {
        private String id;
        private String name;
        private String type;
        private String service;
        private String action;
        @com.fasterxml.jackson.annotation.JsonProperty("compensation")
        @com.fasterxml.jackson.annotation.JsonAlias({"compensateAction"})
        private String compensateAction;
        private String description;
        private Boolean async;
        private String timeout;
        private Integer retry;
        private String wait;
        @com.fasterxml.jackson.annotation.JsonProperty("on_result")
        @com.fasterxml.jackson.annotation.JsonAlias({"onResult"})
        private Map<String, String> onResult;
        @com.fasterxml.jackson.annotation.JsonProperty("timeout_action")
        @com.fasterxml.jackson.annotation.JsonAlias({"timeoutAction"})
        private String timeoutAction;
        private String input;
        private String output;
        private String notes;
        @com.fasterxml.jackson.annotation.JsonProperty("when")
        private String whenCondition;
    }
}
