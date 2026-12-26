package com.deepcommerce.saga.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/** Named contract plans are for simulation only. Never register them as executable definitions. */
@Component
final class SagaDryRunContracts {
    private final Map<String, SagaDefinition> contracts;

    SagaDryRunContracts() throws IOException {
        var mapper = new ObjectMapper(new YAMLFactory());
        var plans = new HashMap<String, SagaDefinition>();
        var resolver = new PathMatchingResourcePatternResolver();
        for (var resource : resolver.getResources("classpath*:saga-contracts/*.yaml")) {
            try (var input = resource.getInputStream()) {
                var node = mapper.readValue(input, ObjectNode.class);
                var name = node.path("name").asText("");
                if (name.isBlank() || !node.path("steps").isArray() || node.path("steps").isEmpty()) {
                    throw new IllegalStateException("Invalid Saga contract " + resource.getFilename());
                }
                node.put("type", name);
                var plan = mapper.treeToValue(node, YamlSagaDefinition.class);
                if (plans.putIfAbsent(name, plan) != null) {
                    throw new IllegalStateException("Duplicate Saga contract " + name);
                }
            }
        }
        contracts = Map.copyOf(plans);
    }

    Optional<SagaDefinition> find(String type) {
        return Optional.ofNullable(contracts.get(type));
    }
}
