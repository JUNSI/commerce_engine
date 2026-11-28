package com.deepcommerce.adminbff.application;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.Yaml;

import jakarta.annotation.PostConstruct;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Service registry backed by contracts/dependencies.yaml.
 * Provides read/write/validate operations for the dependency register.
 */
@Slf4j
@Service
public class ServiceRegistryService {

    @Value("${service.registry.path:../../contracts/dependencies.yaml}")
    private String registryPath;

    private Path resolvedPath;

    @PostConstruct
    public void init() {
        this.resolvedPath = Paths.get(registryPath).toAbsolutePath().normalize();
        log.info("ServiceRegistry path resolved to: {}", resolvedPath);
    }

    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> listDependencies() {
        Map<String, Object> data = loadYaml();
        return (List<Map<String, Object>>) data.getOrDefault("dependencies", List.of());
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> getServiceDetail(String serviceName) {
        List<Map<String, Object>> deps = listDependencies();

        List<Map<String, Object>> asCallee = deps.stream()
                .filter(d -> serviceName.equals(d.get("callee")) || serviceName.equals(d.get("subscriber")))
                .toList();

        List<Map<String, Object>> asCaller = deps.stream()
                .filter(d -> serviceName.equals(d.get("caller")))
                .toList();

        Set<String> interfaces = asCallee.stream()
                .map(d -> String.valueOf(d.getOrDefault("interface", "")))
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toSet());

        Set<String> events = asCallee.stream()
                .map(d -> String.valueOf(d.getOrDefault("event", "")))
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toSet());

        Set<String> callTypes = asCallee.stream()
                .map(d -> String.valueOf(d.getOrDefault("type", "")))
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toSet());

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("serviceName", serviceName);
        result.put("incomingDependencies", asCallee.size());
        result.put("outgoingDependencies", asCaller.size());
        result.put("interfaces", interfaces);
        result.put("events", events);
        result.put("callTypes", callTypes);
        result.put("dependencies", asCallee);
        result.put("calls", asCaller);
        return result;
    }

    public List<String> listAllServices() {
        List<Map<String, Object>> deps = listDependencies();
        Set<String> services = new TreeSet<>();
        for (Map<String, Object> d : deps) {
            if (d.get("caller") != null) services.add(String.valueOf(d.get("caller")));
            if (d.get("callee") != null) services.add(String.valueOf(d.get("callee")));
            if (d.get("subscriber") != null) services.add(String.valueOf(d.get("subscriber")));
        }
        return services.stream().toList();
    }

    public String getRawYaml() {
        try {
            return Files.readString(resolvedPath);
        } catch (IOException e) {
            log.error("Failed to read registry YAML", e);
            throw new IllegalStateException("Failed to read dependencies.yaml", e);
        }
    }

    @SuppressWarnings("unchecked")
    public synchronized void saveRawYaml(String yamlContent) {
        validateYaml(yamlContent);
        try {
            Path backup = resolvedPath.resolveSibling(resolvedPath.getFileName() + ".backup." + System.currentTimeMillis());
            Files.copy(resolvedPath, backup);
            Files.writeString(resolvedPath, yamlContent);
            log.info("Saved dependencies.yaml (backup: {})", backup.getFileName());
        } catch (IOException e) {
            log.error("Failed to write registry YAML", e);
            throw new IllegalStateException("Failed to write dependencies.yaml", e);
        }
    }

    @SuppressWarnings("unchecked")
    public void validateYaml(String yamlContent) {
        Yaml yaml = new Yaml();
        Map<String, Object> data;
        try {
            data = yaml.load(yamlContent);
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid YAML syntax: " + e.getMessage());
        }
        if (data == null || !data.containsKey("dependencies")) {
            throw new IllegalArgumentException("Missing 'dependencies' root key");
        }
        List<Map<String, Object>> deps = (List<Map<String, Object>>) data.get("dependencies");
        if (deps == null) return;

        Set<String> validTypes = Set.of("sync-query", "saga-step", "event-subscription");
        for (int i = 0; i < deps.size(); i++) {
            Map<String, Object> d = deps.get(i);
            String type = String.valueOf(d.getOrDefault("type", ""));
            if (!validTypes.contains(type)) {
                throw new IllegalArgumentException("Entry " + i + ": invalid type '" + type + "'. Must be one of " + validTypes);
            }
            boolean hasCallerCallee = d.containsKey("caller") && d.containsKey("callee");
            boolean hasSubscriber = d.containsKey("subscriber") && d.containsKey("event");
            if (!hasCallerCallee && !hasSubscriber) {
                throw new IllegalArgumentException("Entry " + i + ": must have (caller + callee) or (subscriber + event)");
            }
            if ("saga-step".equals(type) && !d.containsKey("compensation")) {
                throw new IllegalArgumentException("Entry " + i + ": saga-step must have 'compensation' field");
            }
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> loadYaml() {
        Yaml yaml = new Yaml();
        try {
            String content = Files.readString(resolvedPath);
            Map<String, Object> data = yaml.load(content);
            return data != null ? data : Map.of("dependencies", List.of());
        } catch (IOException e) {
            log.error("Failed to read registry YAML", e);
            return Map.of("dependencies", List.of());
        }
    }

    public String getRegistryPath() {
        return resolvedPath.toString();
    }
}
