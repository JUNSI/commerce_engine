package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.domain.entity.SagaDefinition;
import com.deepcommerce.adminbff.domain.entity.SagaDefinitionRepository;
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
public class SagaDefinitionInitializer {

    private final SagaDefinitionRepository sagaDefinitionRepository;

    @PostConstruct
    @Transactional
    public void init() {
        try {
            PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
            Resource[] resources = resolver.getResources("classpath:saga-definitions/*.yaml");
            int loaded = 0;
            for (Resource resource : resources) {
                String yamlContent = new String(resource.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
                SagaYamlParser.ParsedSaga parsed = SagaYamlParser.parse(yamlContent);
                if (parsed == null || parsed.getType() == null || parsed.getType().isBlank()) {
                    log.warn("Skipping invalid saga YAML: {}", resource.getFilename());
                    continue;
                }

                if (!sagaDefinitionRepository.existsBySagaType(parsed.getType())) {
                    SagaDefinition def = new SagaDefinition();
                    def.setSagaType(parsed.getType());
                    def.setSagaName(parsed.getName() != null ? parsed.getName() : parsed.getType());
                    def.setYamlContent(yamlContent);
                    def.setDescription(parsed.getDescription());
                    def.setVersion(1);
                    def.setActive(true);
                    def.setCreatedBy("system");
                    sagaDefinitionRepository.save(def);
                    log.info("Loaded saga definition: {} from {} ({} steps)",
                            parsed.getType(), resource.getFilename(), parsed.getSteps().size());
                    loaded++;
                } else {
                    log.debug("Saga definition {} already exists, skipping", parsed.getType());
                }
            }
            log.info("SagaDefinitionInitializer completed. Loaded {} new definitions from {} files.", loaded, resources.length);
        } catch (Exception e) {
            log.error("Failed to initialize saga definitions", e);
        }
    }
}
