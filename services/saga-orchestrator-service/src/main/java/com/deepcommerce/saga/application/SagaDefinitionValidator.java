package com.deepcommerce.saga.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import jakarta.annotation.PostConstruct;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic, structured validation for Saga YAML definitions. Rejects empty steps,
 * duplicate/unknown fields, invalid service/action pairs, malformed timeout/retry,
 * invalid branch targets, cycles and unreachable steps with field-level errors.
 */
@Component
public class SagaDefinitionValidator {

    private static final Pattern TIMEOUT_PATTERN =
        Pattern.compile("^(none|[1-9]\\d*(ms|s|m|h|d))$", Pattern.CASE_INSENSITIVE);
    private static final Pattern ACTION_PREFIX_PATTERN =
        Pattern.compile("^([A-Za-z][A-Za-z0-9_-]*)\\.");
    private static final Pattern COMPOSER_PATTERN =
        Pattern.compile("^([A-Za-z][A-Za-z0-9_-]*)\\s*\\(");

    private static final Set<String> TOP_LEVEL_FIELDS = Set.of(
        "type", "name", "trigger", "key", "description", "version", "steps", "notes"
    );
    private static final Set<String> STEP_FIELDS = Set.of(
        "id", "name", "type", "service", "action", "compensation", "compensateAction",
        "description", "async", "timeout", "retry", "wait", "on_result", "onResult",
        "timeout_action", "input", "output", "notes", "when", "position"
    );
    private static final Set<String> COMPOSER_ACTIONS = Set.of(
        "parallel", "publish", "wait", "local-cache", "escalate-to-manual", "manual", "manual-ticket",
        "retry-queue", "compensate-all"
    );
    private static final Set<String> STEP_TYPES = Set.of("sync", "async", "branch");
    private static final Set<String> CONTROL_KEYWORDS = Set.of("next", "pause", "compensate-all", "fallback");

    private final ObjectMapper yamlMapper = new ObjectMapper(new YAMLFactory());

    /** canonical service name -> lower-cased action tokens known for that service. */
    private final Map<String, Set<String>> knownActions = new HashMap<>();

    public SagaDefinitionValidator() {
        seedCoreActions();
    }

    @PostConstruct
    void loadKnownActionsFromClasspath() {
        try {
            PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
            Resource[] resources = resolver.getResources("classpath:sagas/*.yaml");
            for (Resource resource : resources) {
                try {
                    JsonNode root = yamlMapper.readTree(resource.getInputStream().readAllBytes());
                    if (root == null || !root.has("steps") || !root.get("steps").isArray()) continue;
                    for (JsonNode step : root.get("steps")) {
                        String service = step.hasNonNull("service") ? step.get("service").asText() : null;
                        String action = step.hasNonNull("action") ? step.get("action").asText() : null;
                        registerAction(service, action);
                    }
                } catch (Exception ignored) {
                    // Legacy/semantic contract files may not parse strictly; static seeded pairs remain.
                }
            }
        } catch (Exception ignored) {
            // Classpath scan is best-effort augmentation of the static action registry.
        }
    }

    private void seedCoreActions() {
        addActions("order-service", "CreateDraftOrder", "create_order", "Confirm", "confirmOrder",
            "CancelDraft", "cancelOrder", "closeOrder", "createReplacementOrder", "cancelReplacementOrder",
            "updateRiskDecision", "submitApproval", "awaitManagerDecision", "applyEcomDecision");
        addActions("payment-service", "Create", "preauthorize", "Close", "cancelPreauth",
            "cancelPayment", "closePayment", "refund", "checkEligibility", "initiate",
            "generateQrCode", "awaitPaymentCallback", "confirmPayment", "charge");
        addActions("inventory-service", "Reserve", "reserveStock", "Release", "releaseStock",
            "reverseStock", "reReserve", "reserveReplacement", "releaseReplacement");
        addActions("compliance-service", "complianceCheck");
        addActions("detection-service", "evaluateRisk", "RiskCheck", "riskCheck", "preAuthCheck",
            "realTimeCheck", "awaitCallback");
        addActions("care-service", "CheckExchangeEligibility", "validateExchange", "validateReturn");
        addActions("cart-service", "Create", "createReplacementCart", "Close", "closeCart");
        addActions("subscription-service", "renew");
        addActions("notification-service", "sendBackInStock", "sendApprovalResult", "sendInvoiceReady",
            "getDetails", "getMime", "validateResend", "resend", "updateResendHistory");
        addActions("catalog-service", "validateBackInStock", "createBackInStock", "awaitRestock",
            "closeBackInStock");
        addActions("campaign-service", "validateRules", "createCampaign", "applyToCart", "generateReport");
        addActions("fapiao-service", "validateDuplicate", "applyInvoice", "awaitStatusSync", "updateInvoiceStatus");
    }

    private void addActions(String service, String... actions) {
        String canonical = normalizeService(service);
        if (canonical == null) return;
        Set<String> set = knownActions.computeIfAbsent(canonical, k -> new HashSet<>());
        for (String action : actions) {
            set.add(normalizeActionToken(action));
        }
    }

    private void registerAction(String serviceText, String actionText) {
        if (actionText == null || actionText.isBlank()) return;
        String action = actionText.trim();
        String service = serviceText;
        String base = action;
        Matcher prefix = ACTION_PREFIX_PATTERN.matcher(action);
        if ((service == null || service.isBlank()) && prefix.find()) {
            service = prefix.group(1);
            base = action.substring(prefix.end());
        }
        String canonical = normalizeService(service);
        if (canonical == null) return;
        String token = normalizeActionToken(base);
        if (!token.isBlank()) {
            knownActions.computeIfAbsent(canonical, k -> new HashSet<>()).add(token);
        }
    }

    public ValidationOutcome validate(String pathType, String yamlContent) {
        return validate(pathType, yamlContent, Map.of());
    }

    public ValidationOutcome validate(String pathType, String yamlContent, Map<String, Object> metadataOverrides) {
        List<ValidationError> errors = new ArrayList<>();
        String normalizedPathType = pathType == null ? null : pathType.trim();
        if (normalizedPathType == null || normalizedPathType.isBlank()) {
            errors.add(error("sagaType", "REQUIRED", "Saga type is required", null, null));
        }
        if (yamlContent == null || yamlContent.isBlank()) {
            errors.add(error("yaml", "REQUIRED", "YAML content is required", null, null));
            return ValidationOutcome.invalid(errors);
        }
        JsonNode root;
        try {
            root = yamlMapper.readTree(yamlContent);
        } catch (Exception e) {
            errors.add(error("yaml", "YAML_PARSE_ERROR", "Invalid YAML: " + rootMessage(e), null, null));
            return ValidationOutcome.invalid(errors);
        }
        if (root == null || !root.isObject()) {
            errors.add(error("yaml", "INVALID_YAML_ROOT", "Saga YAML root must be an object", null, null));
            return ValidationOutcome.invalid(errors);
        }

        // Top-level supported fields (reject unknown instead of silently dropping metadata).
        root.fieldNames().forEachRemaining(field -> {
            if (!TOP_LEVEL_FIELDS.contains(field)) {
                errors.add(error(field, "UNSUPPORTED_FIELD",
                    "Unsupported top-level field '" + field + "'; supported fields: " + TOP_LEVEL_FIELDS, null, null));
            }
        });

        String yamlType = textValue(root, "type", errors);
        String yamlName = textValue(root, "name", errors);
        String effectiveType = (yamlType != null && !yamlType.isBlank()) ? yamlType : yamlName;
        if (effectiveType == null || effectiveType.isBlank()) {
            errors.add(error("type", "REQUIRED", "Saga type/name is required", null, null));
        } else if (normalizedPathType != null && !normalizedPathType.isBlank()
            && !effectiveType.trim().equals(normalizedPathType)) {
            errors.add(error("type", "TYPE_MISMATCH",
                "YAML type '" + effectiveType + "' does not match path saga type '" + normalizedPathType + "'",
                null, null));
        }

        String triggerText = triggerValue(root, errors);
        String keyField = textValue(root, "key", errors);
        String description = textValue(root, "description", errors);
        String metadataVersion = scalarText(root, "version", errors);

        // Apply explicit request metadata overrides (UI metadata sent outside YAML).
        if (metadataOverrides != null) {
            String overrideName = firstNonBlank(metadataOverrides, "name", "sagaName");
            if (overrideName != null) yamlName = overrideName;
            String overrideTrigger = triggerOverride(metadataOverrides);
            if (overrideTrigger != null) triggerText = overrideTrigger;
            String overrideKey = firstNonBlank(metadataOverrides, "key", "keyField");
            if (overrideKey != null) keyField = overrideKey;
            String overrideDescription = firstNonBlank(metadataOverrides, "description");
            if (overrideDescription != null) description = overrideDescription;
            String overrideVersion = firstNonBlank(metadataOverrides, "version", "metadataVersion");
            if (overrideVersion != null) metadataVersion = overrideVersion;
        }

        JsonNode stepsNode = root.get("steps");
        if (stepsNode == null || stepsNode.isNull()) {
            errors.add(error("steps", "EMPTY_STEPS", "At least one executable step is required", null, null));
            return ValidationOutcome.invalid(errors);
        }
        if (!stepsNode.isArray()) {
            errors.add(error("steps", "INVALID_STEPS", "steps must be a list", null, null));
            return ValidationOutcome.invalid(errors);
        }
        if (stepsNode.isEmpty()) {
            errors.add(error("steps", "EMPTY_STEPS", "At least one executable step is required", null, null));
            return ValidationOutcome.invalid(errors);
        }

        List<String> stepNames = new ArrayList<>();
        List<String> stepIds = new ArrayList<>();
        Map<String, Integer> stepLookup = new LinkedHashMap<>();
        Set<String> seenIds = new HashSet<>();
        Set<String> seenNames = new HashSet<>();

        for (int i = 0; i < stepsNode.size(); i++) {
            JsonNode stepNode = stepsNode.get(i);
            String fieldPrefix = "steps[" + i + "]";
            if (stepNode == null || !stepNode.isObject()) {
                errors.add(error(fieldPrefix, "INVALID_STEP", "Step must be an object", i, null));
                continue;
            }
            Set<String> unknownFields = new LinkedHashSet<>();
            stepNode.fieldNames().forEachRemaining(f -> {
                if (!STEP_FIELDS.contains(f)) unknownFields.add(f);
            });
            for (String unknown : unknownFields) {
                errors.add(error(fieldPrefix + "." + unknown, "UNSUPPORTED_FIELD",
                    "Unsupported step field '" + unknown + "'", i, null));
            }

            String id = textValue(stepNode, "id", null);
            String name = textValue(stepNode, "name", null);
            String stepId = (id != null && !id.isBlank()) ? id.trim() : (name != null ? name.trim() : null);
            if (name == null || name.isBlank()) {
                errors.add(error(fieldPrefix + ".name", "REQUIRED", "Step name is required", i, stepId));
            }
            if (id != null && id.isBlank()) {
                errors.add(error(fieldPrefix + ".id", "INVALID_STEP_ID", "Step id must not be blank", i, name));
            }
            if (stepId != null && !stepId.isBlank()) {
                if (!seenIds.add(stepId)) {
                    errors.add(error(fieldPrefix + ".id", "DUPLICATE_STEP_ID",
                        "Duplicate step id: " + stepId, i, stepId));
                }
                if (name != null && !name.isBlank() && !seenNames.add(name.trim())) {
                    errors.add(error(fieldPrefix + ".name", "DUPLICATE_STEP_NAME",
                        "Duplicate step name: " + name.trim(), i, stepId));
                }
                // First occurrence wins for branch target resolution.
                stepLookup.putIfAbsent(stepId, i);
                if (name != null && !name.isBlank()) stepLookup.putIfAbsent(name.trim(), i);
                if (id != null && !id.isBlank()) stepLookup.putIfAbsent(id.trim(), i);
            }
            stepId = stepId == null ? "" : stepId;
            stepIds.add(stepId);
            stepNames.add(name == null ? "" : name.trim());

            String type = textValue(stepNode, "type", null);
            String normalizedType = type == null || type.isBlank() ? "sync" : type.trim().toLowerCase(Locale.ROOT);
            if (!STEP_TYPES.contains(normalizedType)) {
                errors.add(error(fieldPrefix + ".type", "UNSUPPORTED_STEP_TYPE",
                    "Unsupported step type '" + type + "'; executable step types are sync, async, branch", i,
                    stepId));
            }

            String serviceText = textValue(stepNode, "service", null);
            String action = textValue(stepNode, "action", null);
            String wait = textValue(stepNode, "wait", null);
            if (action == null || action.isBlank()) {
                if ("async".equals(normalizedType) && wait != null && !wait.isBlank()) {
                    errors.add(error(fieldPrefix + ".action", "REQUIRED",
                        "Step action is required for async steps", i, stepId));
                } else {
                    errors.add(error(fieldPrefix + ".action", "REQUIRED", "Step action is required", i, stepId));
                }
            } else {
                validateServiceAndAction(fieldPrefix, i, stepId, serviceText, action.trim(), errors);
            }

            validateTimeoutAndRetry(fieldPrefix, i, stepId, stepNode, errors);

            JsonNode onResultNode = stepNode.has("on_result") ? stepNode.get("on_result") : stepNode.get("onResult");
            if (onResultNode != null && !onResultNode.isNull()) {
                if (!onResultNode.isObject()) {
                    errors.add(error(fieldPrefix + ".on_result", "INVALID_ON_RESULT",
                        "on_result must be a map of result codes to actions/targets", i, stepId));
                } else if (onResultNode.isEmpty() && "branch".equals(normalizedType)) {
                    errors.add(error(fieldPrefix + ".on_result", "REQUIRED",
                        "Branch step must define on_result mappings", i, stepId));
                } else {
                    var onResultFields = onResultNode.fields();
                    while (onResultFields.hasNext()) {
                        var entry = onResultFields.next();
                        if (entry.getKey() == null || entry.getKey().isBlank()) {
                            errors.add(error(fieldPrefix + ".on_result", "INVALID_BRANCH_KEY",
                                "on_result keys must not be blank", i, stepId));
                            continue;
                        }
                        if (!entry.getValue().isTextual()) {
                            errors.add(error(fieldPrefix + ".on_result." + entry.getKey(), "INVALID_BRANCH_TARGET",
                                "on_result value must be a string action or target step", i, stepId));
                        }
                    }
                }
            }
        }

        // Validate branch targets and build transition graph.
        int stepCount = stepsNode.size();
        List<Set<Integer>> edges = new ArrayList<>();
        for (int i = 0; i < stepCount; i++) edges.add(new LinkedHashSet<>());
        for (int i = 0; i < stepCount; i++) {
            JsonNode stepNode = stepsNode.get(i);
            if (stepNode == null || !stepNode.isObject()) continue;
            String stepId = stepIds.get(i);
            String fieldPrefix = "steps[" + i + "]";
            JsonNode onResultNode = stepNode.has("on_result") ? stepNode.get("on_result") : stepNode.get("onResult");
            if (onResultNode == null || onResultNode.isNull() || !onResultNode.isObject() || onResultNode.isEmpty()) {
                if (i + 1 < stepCount) edges.get(i).add(i + 1);
                continue;
            }
            boolean hasExplicitTarget = false;
            boolean hasNext = false;
            var fields = onResultNode.fields();
            while (fields.hasNext()) {
                var entry = fields.next();
                if (!entry.getValue().isTextual()) continue;
                String value = entry.getValue().asText().trim();
                if (value.isEmpty()) {
                    errors.add(error(fieldPrefix + ".on_result." + entry.getKey(), "INVALID_BRANCH_TARGET",
                        "Branch target must not be empty", i, stepId));
                    continue;
                }
                String lower = value.toLowerCase(Locale.ROOT);
                if (CONTROL_KEYWORDS.contains(lower) || lower.startsWith("next(")
                    || lower.startsWith("pause(") || lower.startsWith("fallback(")
                    || lower.startsWith("pause ") || lower.startsWith("next ")) {
                    if (lower.equals("next") || lower.startsWith("next(") || lower.startsWith("next ")) {
                        hasNext = true;
                        if (i + 1 < stepCount) edges.get(i).add(i + 1);
                    }
                    // pause / compensate-all / fallback are terminal branch directives.
                    continue;
                }
                String targetRef = stripTargetPrefix(value);
                Integer targetIndex = stepLookup.get(targetRef);
                if (targetIndex == null) {
                    errors.add(error(fieldPrefix + ".on_result." + entry.getKey(), "INVALID_BRANCH_TARGET",
                        "Unknown branch target '" + value + "' in step '" + stepId + "'", i, stepId));
                } else {
                    hasExplicitTarget = true;
                    edges.get(i).add(targetIndex);
                }
            }
            if (!hasExplicitTarget && !hasNext && i + 1 < stepCount) {
                // No explicit routing targets: runtime advances sequentially by default.
                edges.get(i).add(i + 1);
            } else if (hasExplicitTarget && hasNext && i + 1 < stepCount) {
                edges.get(i).add(i + 1);
            }
        }

        detectCycles(edges, stepIds, errors);
        detectUnreachable(edges, stepIds, errors);

        if (!errors.isEmpty()) {
            return ValidationOutcome.invalid(errors);
        }

        try {
            YamlSagaDefinition definition = yamlMapper.treeToValue(root, YamlSagaDefinition.class);
            definition.setEffectiveType(normalizedPathType);
            if (definition.getSteps() == null || definition.getSteps().isEmpty()) {
                errors.add(error("steps", "EMPTY_STEPS", "At least one executable step is required", null, null));
                return ValidationOutcome.invalid(errors);
            }
            Metadata metadata = new Metadata();
            metadata.setSagaName(isBlank(yamlName) ? normalizedPathType : yamlName.trim());
            metadata.setDescription(description);
            metadata.setTriggerEvents(triggerText);
            metadata.setKeyField(keyField);
            metadata.setMetadataVersion(metadataVersion);
            return ValidationOutcome.valid(definition, metadata);
        } catch (Exception e) {
            errors.add(error("yaml", "YAML_PARSE_ERROR", "Invalid saga structure: " + rootMessage(e), null, null));
            return ValidationOutcome.invalid(errors);
        }
    }

    private void validateServiceAndAction(String fieldPrefix, int index, String stepId,
                                          String serviceText, String action, List<ValidationError> errors) {
        boolean composerAction = isComposerAction(action);
        String canonicalService = null;
        String actionToken = normalizeActionToken(action);
        Matcher prefixMatcher = ACTION_PREFIX_PATTERN.matcher(action);
        if (serviceText != null && !serviceText.isBlank()) {
            canonicalService = normalizeService(serviceText);
            if (canonicalService == null) {
                errors.add(error(fieldPrefix + ".service", "UNKNOWN_SERVICE",
                    "Unknown service '" + serviceText.trim() + "'", index, stepId));
                return;
            }
            if (prefixMatcher.find()) {
                String prefixService = normalizeService(prefixMatcher.group(1));
                if (prefixService != null && prefixService.equals(canonicalService)) {
                    actionToken = normalizeActionToken(action.substring(prefixMatcher.end()));
                }
            }
        } else if (prefixMatcher.find()) {
            canonicalService = normalizeService(prefixMatcher.group(1));
            if (canonicalService == null) {
                errors.add(error(fieldPrefix + ".service", "UNKNOWN_SERVICE",
                    "Unknown service prefix in action '" + action + "'", index, stepId));
                return;
            }
            actionToken = normalizeActionToken(action.substring(prefixMatcher.end()));
        } else if (composerAction) {
            return;
        } else {
            errors.add(error(fieldPrefix + ".service", "REQUIRED",
                "Step service is required (or use a service-prefixed action like inventory.Reserve)", index, stepId));
            return;
        }

        if (composerAction && serviceText != null && !serviceText.isBlank()) {
            return;
        }
        Set<String> allowed = knownActions.getOrDefault(canonicalService, Set.of());
        if (!allowed.contains(actionToken)) {
            errors.add(error(fieldPrefix + ".action", "UNKNOWN_ACTION",
                "Unknown action '" + action + "' for service '" + canonicalService + "'", index, stepId));
        }
    }

    private void validateTimeoutAndRetry(String fieldPrefix, int index, String stepId,
                                         JsonNode stepNode, List<ValidationError> errors) {
        JsonNode timeout = stepNode.get("timeout");
        if (timeout != null && !timeout.isNull()) {
            if (!timeout.isTextual()) {
                errors.add(error(fieldPrefix + ".timeout", "INVALID_TIMEOUT",
                    "timeout must be a duration string like 5s, 500ms, 2m, 6h (or none)", index, stepId));
            } else {
                String value = timeout.asText().trim();
                if (!value.isEmpty() && !TIMEOUT_PATTERN.matcher(value).matches()) {
                    errors.add(error(fieldPrefix + ".timeout", "INVALID_TIMEOUT",
                        "Malformed timeout '" + value + "'; expected e.g. 500ms, 5s, 2m, 6h or none", index, stepId));
                }
            }
        }
        JsonNode retry = stepNode.get("retry");
        if (retry != null && !retry.isNull()) {
            boolean valid = false;
            if (retry.isIntegralNumber()) {
                valid = retry.asLong() >= 0;
            } else if (retry.isTextual() && retry.asText().trim().matches("\\d+")) {
                valid = true;
            }
            if (!valid) {
                errors.add(error(fieldPrefix + ".retry", "INVALID_RETRY",
                    "retry must be a non-negative integer", index, stepId));
            }
        }
    }

    private void detectCycles(List<Set<Integer>> edges, List<String> stepIds, List<ValidationError> errors) {
        int n = edges.size();
        int[] color = new int[n]; // 0=unvisited 1=visiting 2=done
        Set<Integer> reported = new HashSet<>();
        for (int i = 0; i < n; i++) {
            if (color[i] == 0) {
                dfsCycle(i, edges, color, reported, errors, stepIds);
            }
        }
    }

    private void dfsCycle(int node, List<Set<Integer>> edges, int[] color, Set<Integer> reported,
                          List<ValidationError> errors, List<String> stepIds) {
        color[node] = 1;
        for (int next : edges.get(node)) {
            if (color[next] == 1) {
                if (reported.add(next)) {
                    String stepId = next < stepIds.size() ? stepIds.get(next) : String.valueOf(next);
                    errors.add(error("steps[" + next + "]", "CYCLE_DETECTED",
                        "Cycle detected in step transitions involving step '" + stepId + "'", next, stepId));
                }
            } else if (color[next] == 0) {
                dfsCycle(next, edges, color, reported, errors, stepIds);
            }
        }
        color[node] = 2;
    }

    private void detectUnreachable(List<Set<Integer>> edges, List<String> stepIds, List<ValidationError> errors) {
        if (edges.isEmpty()) return;
        boolean[] visited = new boolean[edges.size()];
        Deque<Integer> queue = new ArrayDeque<>();
        visited[0] = true;
        queue.add(0);
        while (!queue.isEmpty()) {
            int current = queue.poll();
            for (int next : edges.get(current)) {
                if (next >= 0 && next < visited.length && !visited[next]) {
                    visited[next] = true;
                    queue.add(next);
                }
            }
        }
        for (int i = 0; i < visited.length; i++) {
            if (!visited[i]) {
                String stepId = stepIds.get(i);
                errors.add(error("steps[" + i + "]", "UNREACHABLE_STEP",
                    "Step '" + (isBlank(stepId) ? "index " + i : stepId) + "' is unreachable from the first step",
                    i, stepId));
            }
        }
    }

    private String normalizeActionToken(String action) {
        if (action == null) return "";
        String value = action.trim();
        int paren = value.indexOf('(');
        if (paren > 0) value = value.substring(0, paren);
        int dot = value.lastIndexOf('.');
        if (dot >= 0 && dot + 1 < value.length()) value = value.substring(dot + 1);
        return value.trim().toLowerCase(Locale.ROOT);
    }

    private boolean isComposerAction(String action) {
        if (action == null) return false;
        String value = action.trim().toLowerCase(Locale.ROOT);
        if (COMPOSER_ACTIONS.contains(value)) return true;
        Matcher matcher = COMPOSER_PATTERN.matcher(action.trim());
        if (matcher.find()) {
            return COMPOSER_ACTIONS.contains(matcher.group(1).toLowerCase(Locale.ROOT));
        }
        return false;
    }

    public static String normalizeService(String service) {
        if (service == null || service.isBlank()) return null;
        String key = service.trim().toLowerCase(Locale.ROOT);
        if (key.endsWith("-service")) {
            key = key.substring(0, key.length() - "-service".length());
        }
        return switch (key) {
            case "order" -> "order-service";
            case "payment" -> "payment-service";
            case "inventory" -> "inventory-service";
            case "compliance" -> "compliance-service";
            case "detection" -> "detection-service";
            case "care" -> "care-service";
            case "cart" -> "cart-service";
            case "subscription" -> "subscription-service";
            case "oms" -> "oms-service";
            case "adapter" -> "adapter-service";
            case "notification" -> "notification-service";
            case "fapiao" -> "fapiao-service";
            case "catalog" -> "catalog-service";
            case "campaign" -> "campaign-service";
            default -> null;
        };
    }

    private String stripTargetPrefix(String value) {
        String lower = value.toLowerCase(Locale.ROOT);
        for (String prefix : List.of("goto:", "jump:", "step:", "to:")) {
            if (lower.startsWith(prefix)) {
                return value.substring(prefix.length()).trim();
            }
        }
        return value.trim();
    }

    private String textValue(JsonNode node, String field, List<ValidationError> errors) {
        if (node == null || !node.has(field) || node.get(field).isNull()) return null;
        JsonNode value = node.get(field);
        if (!value.isTextual()) {
            if (errors != null) {
                errors.add(error(field, "INVALID_METADATA", field + " must be a string", null, null));
            }
            return null;
        }
        return value.asText();
    }

    private String scalarText(JsonNode node, String field, List<ValidationError> errors) {
        if (node == null || !node.has(field) || node.get(field).isNull()) return null;
        JsonNode value = node.get(field);
        if (value.isTextual() || value.isNumber() || value.isBoolean()) {
            return value.asText();
        }
        if (errors != null) {
            errors.add(error(field, "INVALID_METADATA", field + " must be a scalar value", null, null));
        }
        return null;
    }

    private String triggerValue(JsonNode root, List<ValidationError> errors) {
        if (root == null || !root.has("trigger") || root.get("trigger").isNull()) return null;
        JsonNode trigger = root.get("trigger");
        if (trigger.isTextual()) return trigger.asText().trim();
        if (trigger.isArray()) {
            List<String> values = new ArrayList<>();
            for (JsonNode item : trigger) {
                if (item == null || item.isNull()) continue;
                if (!item.isTextual() && !item.isNumber()) {
                    errors.add(error("trigger", "INVALID_TRIGGER", "trigger entries must be strings", null, null));
                    continue;
                }
                String text = item.asText().trim();
                if (!text.isEmpty()) values.add(text);
            }
            return String.join(",", values);
        }
        errors.add(error("trigger", "INVALID_TRIGGER", "trigger must be a string or list of strings", null, null));
        return null;
    }

    private String triggerOverride(Map<String, Object> overrides) {
        if (overrides == null) return null;
        Object value = overrides.containsKey("trigger") ? overrides.get("trigger") : overrides.get("triggerEvents");
        if (value == null) return null;
        if (value instanceof Collection<?> collection) {
            List<String> values = new ArrayList<>();
            for (Object item : collection) {
                if (item != null && !String.valueOf(item).isBlank()) values.add(String.valueOf(item).trim());
            }
            return String.join(",", values);
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : text;
    }

    private String firstNonBlank(Map<String, Object> map, String... keys) {
        if (map == null) return null;
        for (String key : keys) {
            Object value = map.get(key);
            if (value != null) {
                String text = String.valueOf(value).trim();
                if (!text.isEmpty()) return text;
            }
        }
        return null;
    }

    private ValidationError error(String field, String code, String message, Integer stepIndex, String stepId) {
        return ValidationError.builder()
            .field(field)
            .code(code)
            .message(message)
            .stepIndex(stepIndex)
            .stepId(stepId)
            .build();
    }

    private static String rootMessage(Throwable e) {
        Throwable root = e;
        while (root.getCause() != null && root.getCause() != root) root = root.getCause();
        return root.getMessage() != null ? root.getMessage() : root.getClass().getSimpleName();
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ValidationError {
        private String field;
        private String code;
        private String message;
        private Integer stepIndex;
        private String stepId;
    }

    @Data
    public static class Metadata {
        private String sagaName;
        private String description;
        private String triggerEvents;
        private String keyField;
        private String metadataVersion;
    }

    @Data
    public static class ValidationOutcome {
        private boolean valid;
        private List<ValidationError> errors;
        private YamlSagaDefinition definition;
        private Metadata metadata;

        public static ValidationOutcome invalid(List<ValidationError> errors) {
            ValidationOutcome outcome = new ValidationOutcome();
            outcome.setValid(false);
            outcome.setErrors(errors == null ? List.of() : List.copyOf(errors));
            return outcome;
        }

        public static ValidationOutcome valid(YamlSagaDefinition definition, Metadata metadata) {
            ValidationOutcome outcome = new ValidationOutcome();
            outcome.setValid(true);
            outcome.setErrors(List.of());
            outcome.setDefinition(definition);
            outcome.setMetadata(metadata);
            return outcome;
        }
    }
}
