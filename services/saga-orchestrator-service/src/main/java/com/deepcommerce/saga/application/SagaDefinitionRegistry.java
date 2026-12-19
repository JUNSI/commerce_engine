package com.deepcommerce.saga.application;

import com.deepcommerce.saga.domain.SagaDefinitionEntity;
import com.deepcommerce.saga.domain.repository.SagaDefinitionRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Runtime Saga definition registry. Classpath definitions form an immutable baseline;
 * ACTIVE database versions are the only DB overrides allowed to replace that baseline
 * at runtime. Draft saves never touch this registry.
 */
@Slf4j
@Component
public class SagaDefinitionRegistry {
    private List<SagaDefinition> definitions;
    private SagaDefinitionRepository definitionRepository;
    private final Map<String, SagaDefinition> registry = new ConcurrentHashMap<>();
    private final Map<String, SagaDefinition> baselines = new ConcurrentHashMap<>();
    private final Set<String> dbOverrideTypes = ConcurrentHashMap.newKeySet();
    private final ObjectMapper yamlMapper = new ObjectMapper(new YAMLFactory());

    @Autowired(required = false)
    private ObjectProvider<SagaDefinitionGovernanceService> governanceServiceProvider;

    @Autowired
    public SagaDefinitionRegistry(List<SagaDefinition> definitions, SagaDefinitionRepository definitionRepository) {
        this.definitions = definitions;
        this.definitionRepository = definitionRepository;
    }

    protected SagaDefinitionRegistry() {
        this.definitions = null;
        this.definitionRepository = null;
    }

    @PostConstruct
    public void init() {
        // 1. Load classpath bean definitions as baseline
        if (definitions != null) {
            for (SagaDefinition def : definitions) {
                if (def == null || def.getType() == null || def.getType().isBlank()) continue;
                baselines.put(def.getType(), def);
                registry.put(def.getType(), def);
                log.info("Registered classpath saga definition: {}", def.getType());
            }
        }

        // 2. Override with ACTIVE database definitions (admin-console managed)
        if (definitionRepository != null) {
            List<SagaDefinitionEntity> dbDefs = definitionRepository.findByActiveTrue();
            for (SagaDefinitionEntity entity : dbDefs) {
                if (entity.getYamlContent() == null || entity.getYamlContent().isBlank()) continue;
                try {
                    YamlSagaDefinition def = yamlMapper.readValue(entity.getYamlContent(), YamlSagaDefinition.class);
                    def.setEffectiveType(entity.getSagaType());
                    registry.put(entity.getSagaType(), def);
                    dbOverrideTypes.add(entity.getSagaType());
                    log.info("Overrode classpath definition with DB version: {} (v{})",
                        entity.getSagaType(), entity.getVersion());
                } catch (Exception e) {
                    log.error("Failed to parse DB saga definition {}: {}", entity.getSagaType(), e.getMessage());
                }
            }
        }

        log.info("SagaDefinitionRegistry initialized with {} definitions ({} classpath baselines)",
            registry.size(), baselines.size());
    }

    public Optional<SagaDefinition> get(String type) {
        return Optional.ofNullable(registry.get(type));
    }

    public Optional<SagaDefinition> getBaseline(String type) {
        return Optional.ofNullable(baselines.get(type));
    }

    public boolean hasBaseline(String type) {
        return baselines.containsKey(type);
    }

    public boolean contains(String type) {
        return registry.containsKey(type);
    }

    /**
     * Register a classpath baseline definition (e.g. from resources/sagas/*.yaml).
     * Does not replace an ACTIVE DB override for the same type.
     */
    public void registerBaseline(SagaDefinition def) {
        if (def == null || def.getType() == null || def.getType().isBlank()) return;
        String type = def.getType();
        baselines.put(type, def);
        if (!dbOverrideTypes.contains(type)) {
            registry.put(type, def);
        }
    }

    /** Runtime registration helper for non-DB definitions. */
    public void register(SagaDefinition def) {
        if (def == null || def.getType() == null || def.getType().isBlank()) return;
        registry.put(def.getType(), def);
    }

    /** Atomically switch the runtime definition to an ACTIVE managed version. */
    public void activateDefinition(String type, SagaDefinition def) {
        if (type == null || type.isBlank() || def == null) return;
        registry.put(type, def);
        dbOverrideTypes.add(type);
    }

    /** Restore the classpath baseline for a type, if one exists. */
    public boolean restoreBaseline(String type) {
        SagaDefinition baseline = baselines.get(type);
        if (baseline == null) return false;
        registry.put(type, baseline);
        dbOverrideTypes.remove(type);
        return true;
    }

    public List<String> listTypes() {
        return List.copyOf(registry.keySet());
    }

    public Optional<SagaDefinitionEntity> getDbDefinition(String type) {
        if (definitionRepository == null) return Optional.empty();
        return definitionRepository.findBySagaType(type);
    }

    /**
     * Compatibility facade: saving now always creates a DRAFT snapshot through governance
     * and never overwrites the live runtime registry.
     */
    public void saveDefinition(String type, String yamlContent, String user) {
        governance().saveDraft(type, yamlContent, Map.of(), user);
    }

    /**
     * Compatibility facade: deactivation checks active instances and restores the previous
     * active version or classpath baseline instead of removing the runtime definition.
     */
    public void deleteDefinition(String type) {
        governance().deactivate(type, "system");
    }

    public List<Map<String, Object>> listDefinitions() {
        return governance().listDefinitions();
    }

    private SagaDefinitionGovernanceService governance() {
        if (governanceServiceProvider == null) {
            throw new IllegalStateException("SagaDefinitionGovernanceService is not available");
        }
        return governanceServiceProvider.getObject();
    }
}
