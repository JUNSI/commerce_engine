package com.deepcommerce.adminbff.application;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Service registry backed by contracts/dependencies.yaml.
 * Provides read/write/validate operations for the dependency register.
 *
 * <p>Path resolution is repository-root based and never depends on the process working
 * directory. Missing files fail with a readable 503-mapped exception and APIs only expose a
 * repository-relative display label, never an absolute host path.</p>
 *
 * <p>Parsing uses SnakeYAML's SafeConstructor with bounded input/alias/codepoint limits.
 * Service metadata is resolved by exact or {@code <name>-service} alias only; prefix matching
 * is intentionally avoided so {@code store-consumer} can never inherit {@code store} metadata.</p>
 */
@Slf4j
@Service
public class ServiceRegistryService {

    private static final Set<String> VALID_TYPES = Set.of("sync-query", "saga-step", "event-subscription");
    /** Runtime-only services referenced in dependency contracts but not listed in the metadata registry. */
    private static final Set<String> RUNTIME_SERVICE_ALIASES = Set.of(
            "commerce-runtime", "payment-runtime", "integration-runtime", "management-runtime");

    @Value("${service.registry.path:${SERVICE_REGISTRY_PATH:contracts/dependencies.yaml}}")
    private String registryPath;

    @Value("${ce.repo.root:${CE_REPO_ROOT:}}")
    private String configuredRepoRoot;

    @Value("${ce.admin.service-registry.max-yaml-bytes:1048576}")
    private int maxYamlBytes = 1_048_576;

    private static final String DEFAULT_REGISTRY_PATH = "contracts/dependencies.yaml";
    private static final String BUNDLED_REGISTRY_RESOURCE = "contracts/dependencies.yaml";

    private Path resolvedPath;
    private Path repositoryRoot;
    private String displayPath;
    private String resolutionError;
    private boolean classpathFallback;

    @PostConstruct
    public void init() {
        resolveRegistryPath();
    }

    private void resolveRegistryPath() {
        resolutionError = null;
        resolvedPath = null;
        classpathFallback = false;
        repositoryRoot = findRepositoryRoot();
        String configured = registryPath == null || registryPath.isBlank()
                ? DEFAULT_REGISTRY_PATH : registryPath.trim();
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
                if (DEFAULT_REGISTRY_PATH.equals(configured.replace('\\', '/')) && classpathRegistryAvailable()) {
                    // Kubernetes images bundle contracts/dependencies.yaml read-only in the Admin BFF jar.
                    classpathFallback = true;
                    resolvedPath = null;
                    displayPath = DEFAULT_REGISTRY_PATH;
                    log.info("ServiceRegistry using bundled read-only classpath resource: {}", BUNDLED_REGISTRY_RESOURCE);
                    return;
                }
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

    private boolean classpathRegistryAvailable() {
        ClassLoader loader = Thread.currentThread().getContextClassLoader();
        if (loader == null) loader = getClass().getClassLoader();
        return loader != null && loader.getResource(BUNDLED_REGISTRY_RESOURCE) != null;
    }

    private String readBundledRegistry() {
        ClassLoader loader = Thread.currentThread().getContextClassLoader();
        if (loader == null) loader = getClass().getClassLoader();
        try (InputStream in = loader == null ? null : loader.getResourceAsStream(BUNDLED_REGISTRY_RESOURCE)) {
            if (in == null) {
                throw new ServiceRegistryUnavailableException("Bundled service registry metadata is not available");
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new ServiceRegistryUnavailableException("Bundled service registry metadata could not be read");
        }
    }

    private Path requireAvailablePath() {
        if (classpathFallback) {
            throw new ServiceRegistryUnavailableException(
                    "Bundled service registry metadata is read-only; update contracts/dependencies.yaml via GitOps or mount a writable registry path");
        }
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

    private Yaml safeYaml() {
        LoaderOptions options = new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        options.setMaxAliasesForCollections(50);
        options.setNestingDepthLimit(50);
        options.setCodePointLimit(Math.max(maxYamlBytes, 1024));
        return new Yaml(new SafeConstructor(options));
    }

    private void enforceSize(String yamlContent) {
        if (yamlContent == null || yamlContent.isBlank()) {
            throw new IllegalArgumentException("Invalid YAML: content is empty");
        }
        int bytes = yamlContent.getBytes(StandardCharsets.UTF_8).length;
        if (bytes > Math.max(maxYamlBytes, 1024)) {
            throw new IllegalArgumentException("Invalid YAML: content exceeds " + maxYamlBytes + " byte limit");
        }
    }

    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> listDependencies() {
        Map<String, Object> data = loadYaml();
        Object raw = data.getOrDefault("dependencies", List.of());
        if (!(raw instanceof List<?> list)) {
            throw new ServiceRegistryUnavailableException(
                    "Service registry file '" + displayPath + "' has a non-list 'dependencies' section");
        }
        return list.stream()
                .filter(Map.class::isInstance)
                .map(item -> (Map<String, Object>) item)
                .collect(Collectors.toList());
    }

    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> listServicesMeta() {
        Map<String, Object> data = loadYaml();
        Object raw = data.getOrDefault("services", List.of());
        if (!(raw instanceof List<?> list)) {
            return List.of();
        }
        return list.stream()
                .filter(Map.class::isInstance)
                .map(item -> (Map<String, Object>) item)
                .collect(Collectors.toList());
    }

    public static String normalizeAlias(String serviceName) {
        if (serviceName == null) return "";
        String value = serviceName.trim().toLowerCase(Locale.ROOT);
        if (value.endsWith("-service") && value.length() > "-service".length()) {
            return value.substring(0, value.length() - "-service".length());
        }
        return value;
    }

    public static boolean sameService(String left, String right) {
        if (left == null || right == null) return false;
        if (left.trim().equalsIgnoreCase(right.trim())) return true;
        String a = normalizeAlias(left);
        String b = normalizeAlias(right);
        return !a.isEmpty() && a.equals(b);
    }

    /**
     * Resolves service metadata by exact name or unambiguous {@code -service} alias only.
     */
    public Map<String, Object> getServiceMeta(String serviceName) {
        if (serviceName == null || serviceName.isBlank()) return null;
        String requested = serviceName.trim();
        List<Map<String, Object>> services = listServicesMeta();
        for (Map<String, Object> meta : services) {
            Object name = meta.get("name");
            if (name != null && requested.equalsIgnoreCase(String.valueOf(name))) {
                return meta;
            }
        }
        String requestedAlias = normalizeAlias(requested);
        for (Map<String, Object> meta : services) {
            Object name = meta.get("name");
            if (name != null && requestedAlias.equals(normalizeAlias(String.valueOf(name)))) {
                return meta;
            }
        }
        return null;
    }

    public List<String> canonicalServiceNames() {
        Set<String> names = new TreeSet<>();
        for (Map<String, Object> meta : listServicesMeta()) {
            Object name = meta.get("name");
            if (name != null && !String.valueOf(name).isBlank()) {
                names.add(String.valueOf(name).trim());
            }
        }
        return new ArrayList<>(names);
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> getServiceDetail(String serviceName) {
        List<Map<String, Object>> deps = listDependencies();
        List<Map<String, Object>> metaList = listServicesMeta();
        Map<String, String> displayNames = new LinkedHashMap<>();
        for (Map<String, Object> meta : metaList) {
            Object name = meta.get("name");
            if (name != null) {
                displayNames.put(String.valueOf(name), String.valueOf(meta.getOrDefault("displayName", name)));
            }
        }
        Map<String, Object> resolvedMeta = getServiceMeta(serviceName);
        String canonicalName = resolvedMeta != null && resolvedMeta.get("name") != null
                ? String.valueOf(resolvedMeta.get("name")) : serviceName;

        List<Map<String, Object>> asCallee = deps.stream()
                .filter(d -> sameService(serviceName, stringValue(d.get("callee")))
                        || sameService(serviceName, stringValue(d.get("subscriber"))))
                .map(d -> enrichDependency(d, displayNames))
                .toList();

        List<Map<String, Object>> asCaller = deps.stream()
                .filter(d -> sameService(serviceName, stringValue(d.get("caller"))))
                .map(d -> enrichDependency(d, displayNames))
                .toList();

        Set<String> interfaces = asCallee.stream()
                .map(d -> stringValue(d.get("interface")))
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toCollection(LinkedHashSet::new));

        Set<String> events = asCallee.stream()
                .map(d -> stringValue(d.get("event")))
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toCollection(LinkedHashSet::new));

        Set<String> callTypes = asCallee.stream()
                .map(d -> stringValue(d.get("type")))
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toCollection(LinkedHashSet::new));

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("serviceName", serviceName);
        result.put("canonicalName", canonicalName);
        result.put("incomingDependencies", asCallee.size());
        result.put("outgoingDependencies", asCaller.size());
        result.put("interfaces", interfaces);
        result.put("events", events);
        result.put("callTypes", callTypes);
        result.put("dependencies", asCallee);
        result.put("calls", asCaller);
        return result;
    }

    private Map<String, Object> enrichDependency(Map<String, Object> raw, Map<String, String> displayNames) {
        Map<String, Object> enriched = new LinkedHashMap<>(raw);
        String caller = stringValue(raw.get("caller"));
        String callee = stringValue(raw.get("callee"));
        String subscriber = stringValue(raw.get("subscriber"));
        if (!caller.isEmpty()) enriched.put("callerDisplayName", displayNameFor(caller, displayNames));
        if (!callee.isEmpty()) enriched.put("calleeDisplayName", displayNameFor(callee, displayNames));
        if (!subscriber.isEmpty()) enriched.put("subscriberDisplayName", displayNameFor(subscriber, displayNames));
        return enriched;
    }

    private String displayNameFor(String service, Map<String, String> displayNames) {
        for (Map.Entry<String, String> entry : displayNames.entrySet()) {
            if (sameService(service, entry.getKey())) return entry.getValue();
        }
        return service;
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
        if (classpathFallback) {
            return readBundledRegistry();
        }
        Path path = requireAvailablePath();
        try {
            return Files.readString(path, StandardCharsets.UTF_8);
        } catch (IOException e) {
            log.error("Failed to read registry YAML", e);
            throw new ServiceRegistryUnavailableException(
                    "Service registry file '" + displayPath + "' could not be read");
        }
    }

    public String contentHash() {
        return sha256(getRawYaml());
    }

    @SuppressWarnings("unchecked")
    public synchronized void saveRawYaml(String yamlContent) {
        saveRawYamlWithBackup(yamlContent);
    }

    @SuppressWarnings("unchecked")
    public synchronized String saveRawYamlWithBackup(String yamlContent) {
        validateYaml(yamlContent);
        Path path = requireAvailablePath();
        if (!Files.isWritable(path)) {
            throw new ServiceRegistryUnavailableException(
                    "Service registry file '" + displayPath + "' is not writable");
        }
        Path backup;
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
            log.info("Saved service registry ({}), backup created: {}", displayPath, backup.getFileName());
            return backup.getFileName().toString();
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
        List<String> errors = validateYamlReport(yamlContent);
        if (!errors.isEmpty()) {
            throw new IllegalArgumentException(String.join("; ", errors));
        }
    }

    /**
     * Structural and cross-reference validation. Returns a list of human-readable issues
     * so the UI can show every problem in a single validation pass.
     */
    @SuppressWarnings("unchecked")
    public List<String> validateYamlReport(String yamlContent) {
        List<String> errors = new ArrayList<>();
        try {
            enforceSize(yamlContent);
        } catch (IllegalArgumentException e) {
            return List.of(e.getMessage());
        }
        Map<String, Object> data;
        try {
            data = safeYaml().load(yamlContent);
        } catch (Exception e) {
            return List.of("Invalid YAML syntax: " + e.getMessage());
        }
        if (data == null) {
            return List.of("Invalid YAML: root document is empty");
        }
        if (!data.containsKey("dependencies")) {
            errors.add("Missing 'dependencies' root key");
        }
        Object rawServices = data.get("services");
        Set<String> knownServices = new HashSet<>(RUNTIME_SERVICE_ALIASES);
        List<String> embeddedInRefs = new ArrayList<>();
        if (rawServices != null) {
            if (!(rawServices instanceof List<?> serviceList)) {
                errors.add("'services' must be a list");
            } else {
                Set<String> seenServices = new HashSet<>();
                for (int i = 0; i < serviceList.size(); i++) {
                    Object item = serviceList.get(i);
                    if (!(item instanceof Map<?, ?> service)) {
                        errors.add("Service entry " + i + ": must be a mapping");
                        continue;
                    }
                    String name = stringValue(service.get("name"));
                    if (name.isEmpty()) {
                        errors.add("Service entry " + i + ": name is required");
                        continue;
                    }
                    String normalized = normalizeAlias(name);
                    if (!seenServices.add(normalized)) {
                        errors.add("Service entry " + i + ": duplicate service name '" + name + "'");
                    }
                    knownServices.add(normalized);
                    if (service.containsKey("k8sService") && stringValue(service.get("k8sService")).isEmpty()) {
                        errors.add("Service entry " + i + ": k8sService must be non-empty when present");
                    }
                    String embeddedIn = stringValue(service.get("embeddedIn"));
                    if (!embeddedIn.isEmpty()) {
                        embeddedInRefs.add(embeddedIn);
                    }
                }
            }
        }
        for (String embeddedIn : embeddedInRefs) {
            if (!knownServices.contains(normalizeAlias(embeddedIn))) {
                errors.add("Service entry: embeddedIn references unknown service '" + embeddedIn + "'");
            }
        }
        Object rawDeps = data.get("dependencies");
        if (rawDeps != null && !(rawDeps instanceof List<?>)) {
            errors.add("'dependencies' must be a list");
        }
        if (!(rawDeps instanceof List<?> rawList)) {
            return errors;
        }
        if (rawList.isEmpty()) {
            errors.add("'dependencies' must contain at least one entry");
        }
        Set<String> seenDependencies = new HashSet<>();
        for (int i = 0; i < rawList.size(); i++) {
            if (!(rawList.get(i) instanceof Map<?, ?> entry)) {
                errors.add("Entry " + i + ": must be a mapping");
                continue;
            }
            Map<String, Object> d = new LinkedHashMap<>((Map<String, Object>) entry);
            String type = stringValue(d.get("type"));
            if (!VALID_TYPES.contains(type)) {
                errors.add("Entry " + i + ": invalid type '" + type + "'. Must be one of " + VALID_TYPES);
                continue;
            }
            boolean hasCallerCallee = d.containsKey("caller") && d.containsKey("callee");
            boolean hasSubscriber = d.containsKey("subscriber") && d.containsKey("event");
            if (!hasCallerCallee && !hasSubscriber) {
                errors.add("Entry " + i + ": must have (caller + callee) or (subscriber + event)");
                continue;
            }
            String caller = stringValue(d.get("caller"));
            String callee = stringValue(d.get("callee"));
            String subscriber = stringValue(d.get("subscriber"));
            if (hasCallerCallee) {
                if (caller.isEmpty() || callee.isEmpty()) {
                    errors.add("Entry " + i + ": caller and callee must be non-empty");
                }
            }
            if (hasSubscriber && (subscriber.isEmpty() || stringValue(d.get("event")).isEmpty())) {
                errors.add("Entry " + i + ": subscriber and event must be non-empty");
            }
            if ("saga-step".equals(type) && !d.containsKey("compensation")) {
                errors.add("Entry " + i + ": saga-step must have 'compensation' field");
            }
            if ("sync-query".equals(type) && stringValue(d.get("interface")).isEmpty()) {
                errors.add("Entry " + i + ": sync-query must have an 'interface' field");
            }
            for (String ref : List.of(caller, callee, subscriber)) {
                if (!ref.isEmpty() && !knownServices.isEmpty()
                        && !knownServices.contains(normalizeAlias(ref))) {
                    errors.add("Entry " + i + ": references unknown service '" + ref + "'");
                }
            }
            String key = String.join("|", type, caller, callee, subscriber, stringValue(d.get("event")),
                    stringValue(d.get("interface")));
            if (!seenDependencies.add(key)) {
                errors.add("Entry " + i + ": duplicate dependency '" + key + "'");
            }
        }
        return errors;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> loadYaml() {
        try {
            String content = classpathFallback ? readBundledRegistry() : Files.readString(requireAvailablePath(), StandardCharsets.UTF_8);
            Map<String, Object> data = safeYaml().load(content);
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
        return classpathFallback || (resolutionError == null && resolvedPath != null
                && Files.exists(resolvedPath) && Files.isRegularFile(resolvedPath));
    }

    public boolean isReadOnly() {
        return classpathFallback || (resolvedPath != null && !Files.isWritable(resolvedPath));
    }

    public Long lastModifiedMillis() {
        if (classpathFallback) return null;
        try {
            Path path = requireAvailablePath();
            return Files.getLastModifiedTime(path).toMillis();
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * List all backup files for the registry.
     */
    public List<Map<String, Object>> listBackups() {
        try {
            if (classpathFallback || resolvedPath == null || resolutionError != null) {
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

    public String readBackupContent(String backupFileName) {
        Path backupPath = requireBackupPath(backupFileName);
        try {
            return Files.readString(backupPath, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new ServiceRegistryUnavailableException("Failed to read service registry backup");
        }
    }

    private Path requireBackupPath(String backupFileName) {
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
        return backupPath;
    }

    /**
     * Restore a backup file to be the current registry. Direct restore is reserved for
     * controlled internal operations; the Admin Console uses the proposal workflow.
     */
    public synchronized void restoreBackup(String backupFileName) {
        Path current = requireAvailablePath();
        Path backupPath = requireBackupPath(backupFileName);
        String fileName = current.getFileName().toString();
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

    public static String sha256(String content) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(content.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            return null;
        }
    }

    private static String stringValue(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }
}
