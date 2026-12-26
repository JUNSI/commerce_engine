package com.deepcommerce.saga.application;

import com.deepcommerce.saga.domain.SagaStep;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Data;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class YamlSagaDefinition implements SagaDefinition {

    @JsonProperty("type")
    private String type;
    private String name;
    private Object trigger;
    private String key;
    private String description;
    /** Metadata revision authored by the designer (distinct from the integer governance version). */
    private String version;
    private String notes;
    private List<StepDef> steps;
    @JsonIgnore
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Override
    public String getType() {
        if (type != null && !type.isBlank()) {
            return type.trim();
        }
        if (name != null && !name.isBlank()) {
            return name.trim();
        }
        return null;
    }

    public void setEffectiveType(String effectiveType) {
        if (effectiveType != null && !effectiveType.isBlank()) {
            this.type = effectiveType.trim();
            if (this.name == null || this.name.isBlank()) {
                this.name = this.type;
            }
        }
    }

    public String getMetadataName() {
        if (name != null && !name.isBlank()) {
            return name.trim();
        }
        return getType();
    }

    public String getTriggerText() {
        if (trigger == null) {
            return null;
        }
        if (trigger instanceof Collection<?> collection) {
            List<String> values = new ArrayList<>();
            for (Object item : collection) {
                if (item != null && !String.valueOf(item).isBlank()) {
                    values.add(String.valueOf(item).trim());
                }
            }
            return String.join(",", values);
        }
        return String.valueOf(trigger).trim();
    }

    @Override
    public List<StepDef> getSteps() {
        return steps == null ? List.of() : steps;
    }

    @Override
    public List<SagaStep> buildSteps(Map<String, Object> payload) {
        List<SagaStep> result = new ArrayList<>();
        List<StepDef> safeSteps = getSteps();
        for (int i = 0; i < safeSteps.size(); i++) {
            StepDef def = safeSteps.get(i);
            if (def == null) {
                continue;
            }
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
            return explicitService.trim();
        }
        if (action == null || action.isBlank()) {
            return null;
        }
        // Derive service from action like "inventory.Reserve(...)" or "payment.Create"
        Matcher m = SERVICE_PATTERN.matcher(action.trim());
        return m.find() ? m.group(1) + "-service" : null;
    }
}
