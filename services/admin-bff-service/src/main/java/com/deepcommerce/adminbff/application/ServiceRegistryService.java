package com.deepcommerce.adminbff.application;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Service registry backed by contracts/dependencies.yaml.
 * Provides read/write/validate operations for the dependency register.
 *
 * <p>Path resolution is repository-root based and never depends on the process working
 * directory. Missing files fail with a readable 503-mapped exception and APIs only expose a
 * repository-relative display label, never an absolute host path.</p>
 */
@Slf4j
@Service
public class ServiceRegistryService {

    @Value("${service.registry.path:${SERVICE_REGISTRY_PATH:contracts/dependencies.yaml}}")
    private String registryPath;

    @Value("${ce.repo.root:${CE_REPO_ROOT:}}")
    private String configuredRepoRoot;

    private Path resolvedPath;
    private Path repositoryRoot;
    private String displayPath;
    private String resolutionError;

    @PostConstruct
    public void init() {
        resolveRegistryPath();
    }

    private void resolveRegistryPath() {
        resolutionError = null;
        resolvedPath = null;
        repositoryRoot = findRepositoryRoot();
        String configured = registryPath == null || registryPath.isBlank()
                ? "contracts/dependencies.yaml" : registryPath.trim();
        try {
            Path configuredPath = Paths.get(configured);
            Path candidate;
            if (configuredPath.isAbsolute()) {
                candidate = configuredPath.normalize();
                // Explicit absolute paths are operator-provided (e.g. container mount /contracts/dependencies.yaml).
                displayPath = candidate.getFileName() != null ? candidate.getFileName().toString() : configured;
            } else {
                Path root = repositoryRoot != null ? repositoryRoot : Paths.get("").toAbsolutePath().normalize();
                candidate = root.resolve(configured).normalize();
                if (!candidate.startsWith(root)) {
                    resolutionError = "Service registry path '" + configured
                            + "' escapes the repository root and is rejected";
                    log.error(resolutionError);
                    return;
                }
                displayPath = root.relativize(candidate).toString().replace('\\', '/');
            }
            this.resolvedPath = candidate;
            if (!Files.exists(candidate) || !Files.isRegularFile(candidate)) {
                resolutionError = "Service registry file '" + displayPath
                        + "' was not found; configure SERVICE_REGISTRY_PATH relative to the repository root";
            } else if (!Files.isReadable(candidate)) {
                resolutionError = "Service registry file '" + displayPath + "' is not readable";
            }
        } catch (Exception e) {
            resolutionError = "Service registry path is invalid: " + configured;
            log.error("Failed to resolve service registry path: {}", e.getMessage());
        }
        if (resolutionError == null) {
            log.info("ServiceRegistry path resolved to repository-relative path: {}", displayPath);
        } else {
            log.warn("ServiceRegistry unavailable: {}", resolutionError);
        }
    }

    private Path findRepositoryRoot() {
        if (configuredRepoRoot != null && !configuredRepoRoot.isBlank()) {
            Path override = Paths.get(configuredRepoRoot.trim()).toAbsolutePath().normalize();
            if (Files.isDirectory(override)) {
                return override;
            }
        }
        Path current = Paths.get("").toAbsolutePath().normalize();
        for (Path cursor = current; cursor != null; cursor = cursor.getParent()) {
            if (Files.exists(cursor.resolve("pom.xml")) && Files.isDirectory(cursor.resolve("contracts"))) {
                return cursor;
            }
            if (Files.exists(cursor.resolve("contracts/dependencies.yaml"))) {
                return cursor;
            }
        }
        return null;
    }

    private Path requireAvailablePath() {
        if (resolutionError != null || resolvedPath == null) {
            throw new ServiceRegistryUnavailableException(resolutionError != null
                    ? resolutionError : "Service registry is not configured");
        }
        if (!Files.exists(resolvedPath) || !Files.isRegularFile(resolvedPath)) {
            throw new ServiceRegistryUnavailableException(
                    "Service registry file '" + displayPath + "' is not available");
        }
        return resolvedPath;
    }

    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> listDependencies() {
        Map<String, Object> data = loadYaml();
        return (List<Map<String, Object>>) data.getOrDefault("dependencies", List.of());
    }

    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> listServicesMeta() {
        Map<String, Object> data = loadYaml();
        return (List<Map<String, Object>>) data.getOrDefault("services", List.of());
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> getServiceMeta(String serviceName) {
        List<Map<String, Object>> services = listServicesMeta();
        return services.stream()
                .filter(s -> serviceName.equals(s.get("name")))
                .findFirst()
                .orElse(null);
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
        Set<String> services = new TreeSet<>();
        // 1. 优先从 services 元数据数组读取（单一事实来源）
        List<Map<String, Object>> metaList = listServicesMeta();
        for (Map<String, Object> m : metaList) {
            if (m.get("name") != null) services.add(String.valueOf(m.get("name")));
        }
        // 2. 兜底：从依赖关系中提取（兼容没有 services 字段的旧 YAML）
        List<Map<String, Object>> deps = listDependencies();
        for (Map<String, Object> d : deps) {
            if (d.get("caller") != null) services.add(String.valueOf(d.get("caller")));
            if (d.get("callee") != null) services.add(String.valueOf(d.get("callee")));
            if (d.get("subscriber") != null) services.add(String.valueOf(d.get("subscriber")));
        }
        return services.stream().toList();
    }

    public String getRawYaml() {
        Path path = requireAvailablePath();
        try {
            return Files.readString(path, StandardCharsets.UTF_8);
        } catch (IOException e) {
            log.error("Failed to read registry YAML", e);
            throw new ServiceRegistryUnavailableException(
                    "Service registry file '" + displayPath + "' could not be read");
        }
    }

    @SuppressWarnings("unchecked")
    public synchronized void saveRawYaml(String yamlContent) {
        validateYaml(yamlContent);
        Path path = requireAvailablePath();
        if (!Files.isWritable(path)) {
            throw new ServiceRegistryUnavailableException(
                    "Service registry file '" + displayPath + "' is not writable");
        }
        Path backup = null;
        Path temp = null;
        try {
            backup = path.resolveSibling(path.getFileName() + ".backup." + System.currentTimeMillis());
            Files.copy(path, backup, StandardCopyOption.REPLACE_EXISTING);
            temp = path.resolveSibling("." + path.getFileName() + ".tmp." + System.nanoTime());
            Files.writeString(temp, yamlContent, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            // Validate before publishing the new content.
            validateYaml(Files.readString(temp, StandardCharsets.UTF_8));
            try {
                Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException ex) {
                Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING);
            }
            temp = null;
            log.info("Saved service registry ({}), backup created", displayPath);
        } catch (IOException e) {
            log.error("Failed to write registry YAML", e);
            throw new ServiceRegistryUnavailableException(
                    "Service registry file '" + displayPath + "' could not be written");
        } finally {
            if (temp != null) {
                try { Files.deleteIfExists(temp); } catch (IOException ignored) { }
            }
        }
    }

    @SuppressWarnings("unchecked")
    public void validateYaml(String yamlContent) {
        if (yamlContent == null || yamlContent.isBlank()) {
            throw new IllegalArgumentException("Invalid YAML: content is empty");
        }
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
        Object rawDeps = data.get("dependencies");
        if (rawDeps == null) return;
        if (!(rawDeps instanceof List<?> rawList)) {
            throw new IllegalArgumentException("'dependencies' must be a list");
        }
        Set<String> validTypes = Set.of("sync-query", "saga-step", "event-subscription");
        for (int i = 0; i < rawList.size(); i++) {
            if (!(rawList.get(i) instanceof Map<?, ?> entry)) {
                throw new IllegalArgumentException("Entry " + i + ": must be a mapping");
            }
            Map<String, Object> d = (Map<String, Object>) entry;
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
        Path path = requireAvailablePath();
        Yaml yaml = new Yaml();
        try {
            String content = Files.readString(path, StandardCharsets.UTF_8);
            Map<String, Object> data = yaml.load(content);
            return data != null ? data : Map.of("dependencies", List.of());
        } catch (IOException e) {
            log.error("Failed to read registry YAML", e);
            throw new ServiceRegistryUnavailableException(
                    "Service registry file '" + displayPath + "' could not be read");
        } catch (Exception e) {
            log.error("Failed to parse registry YAML", e);
            throw new ServiceRegistryUnavailableException(
                    "Service registry file '" + displayPath + "' contains invalid YAML");
        }
    }

    /** Repository-relative display path (never an absolute host path). */
    public String getRegistryPath() {
        return getRegistryDisplayPath();
    }

    public String getRegistryDisplayPath() {
        return displayPath != null ? displayPath : "contracts/dependencies.yaml";
    }

    public boolean isAvailable() {
        return resolutionError == null && resolvedPath != null
                && Files.exists(resolvedPath) && Files.isRegularFile(resolvedPath);
    }

    /**
     * List all backup files for the registry.
     */
    public List<Map<String, Object>> listBackups() {
        try {
            if (resolvedPath == null || resolutionError != null) {
                return List.of();
            }
            Path parent = resolvedPath.getParent();
            if (parent == null) return List.of();
            String fileName = resolvedPath.getFileName().toString();
            if (!Files.isDirectory(parent)) return List.of();
            try (var stream = Files.list(parent)) {
                return stream
                        .filter(p -> p.getFileName().toString().startsWith(fileName + ".backup."))
                        .sorted((a, b) -> {
                            try {
                                return -Long.compare(Files.getLastModifiedTime(a).toMillis(), Files.getLastModifiedTime(b).toMillis());
                            } catch (IOException e) {
                                return 0;
                            }
                        })
                        .map(p -> {
                            Map<String, Object> m = new LinkedHashMap<>();
                            String name = p.getFileName().toString();
                            String ts = name.substring(name.lastIndexOf(".backup.") + 7);
                            m.put("fileName", name);
                            m.put("timestamp", ts);
                            try {
                                m.put("size", Files.size(p));
                                m.put("modifiedAt", Files.getLastModifiedTime(p).toMillis());
                            } catch (IOException e) {
                                m.put("size", 0);
                            }
                            return m;
                        })
                        .toList();
            }
        } catch (IOException e) {
            log.error("Failed to list backups", e);
            return List.of();
        }
    }

    /**
     * Restore a backup file to be the current registry.
     */
    public synchronized void restoreBackup(String backupFileName) {
        if (backupFileName == null || backupFileName.isBlank()
                || backupFileName.contains("/") || backupFileName.contains("\\")
                || backupFileName.contains("..")) {
            throw new IllegalArgumentException("Invalid backup file name");
        }
        Path current = requireAvailablePath();
        Path parent = current.getParent();
        if (parent == null) throw new IllegalStateException("Cannot resolve registry directory");
        String fileName = current.getFileName().toString();
        if (!backupFileName.startsWith(fileName + ".backup.")) {
            throw new IllegalArgumentException("Backup file does not belong to the service registry");
        }
        Path backupPath = parent.resolve(backupFileName).normalize();
        if (!backupPath.startsWith(parent) || !Files.isRegularFile(backupPath)) {
            throw new IllegalArgumentException("Backup file not found: " + backupFileName);
        }
        try {
            String content = Files.readString(backupPath, StandardCharsets.UTF_8);
            validateYaml(content);
            Path currentBackup = current.resolveSibling(fileName + ".backup.before-restore." + System.currentTimeMillis());
            Files.copy(current, currentBackup, StandardCopyOption.REPLACE_EXISTING);
            Files.copy(backupPath, current, StandardCopyOption.REPLACE_EXISTING);
            log.info("Restored service registry from backup {} (previous state preserved)", backupFileName);
        } catch (IOException e) {
            log.error("Failed to restore backup: {}", backupFileName, e);
            throw new ServiceRegistryUnavailableException("Failed to restore service registry backup");
        }
    }
}
