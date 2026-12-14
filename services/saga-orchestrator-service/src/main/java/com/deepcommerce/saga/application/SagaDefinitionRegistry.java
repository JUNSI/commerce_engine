package com.deepcommerce.saga.application;

import com.deepcommerce.saga.domain.SagaDefinitionEntity;
import com.deepcommerce.saga.domain.repository.SagaDefinitionRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

@Slf4j
@Component
public class SagaDefinitionRegistry {
    private List<SagaDefinition> definitions;
    private SagaDefinitionRepository definitionRepository;
    private Map<String, SagaDefinition> registry = new HashMap<>();
    private final Map<String, SagaDefinition> previewContracts = new HashMap<>();
    private ObjectMapper yamlMapper = new ObjectMapper(new YAMLFactory());

    @Autowired
    public SagaDefinitionRegistry(List<SagaDefinition> definitions, SagaDefinitionRepository definitionRepository) {
        this.definitions = definitions;
        this.definitionRepository = definitionRepository;
    }

    protected SagaDefinitionRegistry() {
        this.definitions = null;
        this.definitionRepository = null;
        this.registry = new HashMap<>();
        this.yamlMapper = new ObjectMapper(new YAMLFactory());
    }

    @PostConstruct
    public void init() {
        // 1. Load classpath definitions (YAML files) as baseline
        for (SagaDefinition def : definitions) {
            registry.put(def.getType(), def);
            log.info("Registered classpath saga definition: {}", def.getType());
        }

        // 2. Override with database definitions (admin-console managed)
        List<SagaDefinitionEntity> dbDefs = definitionRepository.findByActiveTrue();
        for (SagaDefinitionEntity entity : dbDefs) {
            try {
                YamlSagaDefinition def = yamlMapper.readValue(entity.getYamlContent(), YamlSagaDefinition.class);
                registry.put(def.getType(), def);
                log.info("Overrode classpath definition with DB version: {} (v{})", def.getType(), entity.getVersion());
            } catch (Exception e) {
                log.error("Failed to parse DB saga definition {}: {}", entity.getSagaType(), e.getMessage());
            }
        }

        log.info("SagaDefinitionRegistry initialized with {} definitions", registry.size());
    }

    public Optional<SagaDefinition> get(String type) {
        return Optional.ofNullable(registry.get(type));
    }

    // A named contract may describe actions the live executor cannot perform.
    void registerPreview(SagaDefinition definition) {
        previewContracts.put(definition.getType(), definition);
    }

    Optional<SagaDefinition> preview(String type) {
        return Optional.ofNullable(previewContracts.get(type));
    }

    public boolean contains(String type) {
        return registry.containsKey(type);
    }

    public void register(SagaDefinition def) {
        registry.put(def.getType(), def);
    }

    public void unregister(String type) {
        registry.remove(type);
    }

    public List<String> listTypes() {
        return List.copyOf(registry.keySet());
    }

    @Transactional
    public void saveDefinition(String type, String yamlContent, String user) {
        try {
            // Validate YAML before saving
            YamlSagaDefinition def = yamlMapper.readValue(yamlContent, YamlSagaDefinition.class);
            if (def.getType() == null || def.getType().isBlank()) {
                throw new IllegalArgumentException("Saga type must not be empty");
            }

            Optional<SagaDefinitionEntity> existing = definitionRepository.findBySagaType(type);
            SagaDefinitionEntity entity = existing.orElse(new SagaDefinitionEntity());
            entity.setSagaType(type);
            entity.setSagaName(def.getType());
            entity.setYamlContent(yamlContent);
            entity.setActive(true);
            entity.setUpdatedBy(user);
            if (existing.isPresent()) {
                entity.setVersion((entity.getVersion() != null ? entity.getVersion() : 1) + 1);
            } else {
                entity.setVersion(1);
                entity.setCreatedBy(user);
            }
            definitionRepository.save(entity);

            // Update runtime registry
            registry.put(type, def);
            log.info("Saved saga definition {} (v{}) by user {}", type, entity.getVersion(), user);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid saga YAML: " + e.getMessage(), e);
        }
    }

    @Transactional
    public void deleteDefinition(String type) {
        definitionRepository.findBySagaType(type).ifPresent(entity -> {
            entity.setActive(false);
            definitionRepository.save(entity);
        });
        registry.remove(type);
        log.info("Deleted saga definition {}", type);
    }

    public List<Map<String, Object>> listDefinitions() {
        List<SagaDefinitionEntity> dbDefs = definitionRepository.findByActiveTrue();
        return dbDefs.stream().map(e -> {
            Map<String, Object> map = new HashMap<>();
            map.put("id", e.getId());
            map.put("sagaType", e.getSagaType());
            map.put("sagaName", e.getSagaName());
            map.put("description", e.getDescription());
            map.put("version", e.getVersion());
            map.put("active", e.getActive());
            map.put("createdAt", e.getCreatedAt());
            map.put("updatedAt", e.getUpdatedAt());
            return map;
        }).collect(Collectors.toList());
    }

    public Optional<SagaDefinitionEntity> getDbDefinition(String type) {
        return definitionRepository.findBySagaType(type);
    }
}
