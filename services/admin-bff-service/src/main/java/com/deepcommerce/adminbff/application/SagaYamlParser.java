package com.deepcommerce.adminbff.application;

import lombok.Data;
import org.yaml.snakeyaml.Yaml;

import java.util.*;

public class SagaYamlParser {

    @Data
    public static class ParsedStep {
        private String name;
        private String type;
        private String service;
        private String action;
        private String compensation;
        private String compensateAction;
        private String wait;
        private String timeout;
        private Integer retry;
        private Map<String, String> onResult;
        private String notes;
        private boolean async;
    }

    @Data
    public static class ParsedSaga {
        private String name;
        private String type;
        private List<String> trigger;
        private String key;
        private String description;
        private String version;
        private List<ParsedStep> steps;
    }

    @SuppressWarnings("unchecked")
    public static ParsedSaga parse(String yamlText) {
        Yaml yaml = new Yaml();
        Map<String, Object> doc = yaml.load(yamlText);
        if (doc == null) return null;

        ParsedSaga saga = new ParsedSaga();
        saga.setName((String) doc.get("name"));
        saga.setType((String) doc.get("type"));
        saga.setKey((String) doc.getOrDefault("key", "orderId"));
        saga.setDescription((String) doc.get("description"));
        saga.setVersion((String) doc.getOrDefault("version", "1.0"));

        Object triggerObj = doc.get("trigger");
        if (triggerObj instanceof List<?>) {
            saga.setTrigger(((List<?>) triggerObj).stream().map(Object::toString).toList());
        } else {
            saga.setTrigger(List.of());
        }

        List<ParsedStep> steps = new ArrayList<>();
        Object stepsObj = doc.get("steps");
        if (stepsObj instanceof List<?>) {
            for (Object s : (List<?>) stepsObj) {
                if (s instanceof Map<?, ?> m) {
                    ParsedStep step = new ParsedStep();
                    step.setName((String) m.get("name"));
                    step.setType((String) m.get("type"));
                    step.setService((String) m.get("service"));
                    step.setAction((String) m.get("action"));
                    step.setCompensation((String) m.get("compensation"));
                    step.setCompensateAction((String) m.get("compensateAction"));
                    step.setWait((String) m.get("wait"));
                    step.setTimeout((String) m.get("timeout"));
                    Object retry = m.get("retry");
                    if (retry instanceof Number) {
                        step.setRetry(((Number) retry).intValue());
                    }
                    Object onResult = m.get("on_result");
                    if (onResult instanceof Map<?, ?>) {
                        Map<String, String> or = new LinkedHashMap<>();
                        for (Map.Entry<?, ?> e : ((Map<?, ?>) onResult).entrySet()) {
                            if (e.getKey() == null || e.getValue() == null) {
                                throw new IllegalArgumentException("Invalid saga result mapping");
                            }
                            or.put(e.getKey().toString(), e.getValue().toString());
                        }
                        step.setOnResult(or);
                    }
                    step.setNotes((String) m.get("notes"));
                    Object async = m.get("async");
                    step.setAsync(Boolean.TRUE.equals(async) || "async".equals(step.getType()));
                    steps.add(step);
                } else {
                    throw new IllegalArgumentException("Invalid saga step");
                }
            }
        }
        saga.setSteps(steps);
        return saga;
    }
}
