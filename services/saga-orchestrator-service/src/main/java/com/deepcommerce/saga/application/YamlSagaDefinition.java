package com.deepcommerce.saga.application;

import com.deepcommerce.saga.domain.SagaStep;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class YamlSagaDefinition implements SagaDefinition {

    @JsonProperty("type")
    private String type;
    private List<StepDef> steps;
    @JsonIgnore
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Override
    public String getType() {
        return type;
    }

    @Override
    public List<StepDef> getSteps() {
        return steps;
    }

    @Override
    public List<SagaStep> buildSteps(Map<String, Object> payload) {
        List<SagaStep> result = new ArrayList<>();
        for (int i = 0; i < steps.size(); i++) {
            StepDef def = steps.get(i);
            SagaStep step = new SagaStep();
            step.setStepName(def.getName());
            step.setStepOrder(i);
            step.setServiceName(parseServiceName(def.getService(), def.getAction()));
            step.setActionType(def.getAction());
            step.setCompensateAction(def.getCompensateAction());
            step.setStatus("PENDING");
            step.setAsync(def.getAsync() != null ? def.getAsync() : "async".equals(def.getType()));
            step.setStepTimeout(def.getTimeout());
            step.setMaxRetry(def.getRetry() != null ? def.getRetry() : 0);
            step.setWaitCondition(def.getWait());
            step.setTimeoutAction(def.getTimeoutAction());
            step.setInputSchema(def.getInput());
            step.setOutputSchema(def.getOutput());
            if (def.getOnResult() != null) {
                try {
                    step.setOnResultMapping(objectMapper.writeValueAsString(def.getOnResult()));
                } catch (Exception e) {
                    step.setOnResultMapping(null);
                }
            }
            result.add(step);
        }
        return result;
    }

    private static final Pattern SERVICE_PATTERN = Pattern.compile("^(\\w+)\\.");

    private String parseServiceName(String explicitService, String action) {
        if (explicitService != null && !explicitService.isBlank()) {
            return explicitService;
        }
        if (action == null || action.isBlank()) {
            return null;
        }
        // Derive service from action like "inventory.Reserve(...)" or "payment.Create"
        Matcher m = SERVICE_PATTERN.matcher(action);
        return m.find() ? m.group(1) + "-service" : null;
    }
}
