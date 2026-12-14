package com.deepcommerce.saga.application;

import com.deepcommerce.saga.domain.SagaDefinitionEntity;
import com.deepcommerce.saga.domain.repository.SagaDefinitionRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;

@Slf4j
@Component
@RequiredArgsConstructor
public class YamlSagaLoader {

    private final SagaDefinitionRegistry registry;
    private final SagaDefinitionRepository definitionRepository;
    private final ObjectMapper objectMapper = new ObjectMapper(new YAMLFactory());

    @PostConstruct
    @Transactional
    public void load() {
        try {
            PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
            Resource[] resources = resolver.getResources("classpath:sagas/*.yaml");
            for (Resource resource : resources) {
                String yamlContent = resource.getContentAsString(StandardCharsets.UTF_8);
                YamlSagaDefinition def = objectMapper.readValue(yamlContent, YamlSagaDefinition.class);
                if (def.getType() == null || def.getType().isBlank()) {
                    // Only packaged, name-keyed workflow contracts are eligible for preview.
                    // Do not seed them into the active registry or the database.
                    String name = objectMapper.readTree(yamlContent).path("name").asText("");
                    if (def.getType() == null && !name.isBlank() && (name + ".yaml").equals(resource.getFilename())
                            && def.getSteps() != null && !def.getSteps().isEmpty()) {
                        def.setType(name);
                        registry.registerPreview(def);
                    } else {
                        log.warn("Skipping YAML saga definition with no type in {}", resource.getFilename());
                    }
                    continue;
                }
                if (def.getSteps() == null) {
                    log.warn("Skipping YAML saga definition {} with no steps in {}", def.getType(), resource.getFilename());
                    continue;
                }
                registry.register(def);
                log.info("Loaded YAML saga definition: {} from {} with {} steps", def.getType(), resource.getFilename(), def.getSteps().size());
                for (SagaDefinition.StepDef step : def.getSteps()) {
                    log.info("  Step: name={}, service={}, action={}, timeout={}, compensation={}, async={}",
                            step.getName(), step.getService(), step.getAction(), step.getTimeout(), step.getCompensateAction(), step.getAsync());
                }

                // Seed to database if not exists, so admin-console can manage it
                if (!definitionRepository.existsBySagaType(def.getType())) {
                    SagaDefinitionEntity entity = new SagaDefinitionEntity();
                    entity.setSagaType(def.getType());
                    entity.setSagaName(def.getType());
                    entity.setDescription("Auto-loaded from classpath: " + resource.getFilename());
                    entity.setYamlContent(yamlContent);
                    entity.setVersion(1);
                    entity.setActive(true);
                    entity.setCreatedBy("system");
                    definitionRepository.save(entity);
                    log.info("Seeded saga definition {} to database", def.getType());
                }
            }
            log.info("Total YAML saga definitions loaded: {}", resources.length);
        } catch (Exception e) {
            log.error("Failed to load YAML saga definitions", e);
        }
    }
}
