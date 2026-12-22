package com.deepcommerce.saga.application;

import com.deepcommerce.saga.application.dto.SagaDryRunResponse;
import com.deepcommerce.saga.domain.SagaDefinitionEntity;
import com.deepcommerce.saga.domain.SagaDefinitionVersion;
import com.deepcommerce.saga.domain.repository.SagaDefinitionRepository;
import com.deepcommerce.saga.domain.repository.SagaDefinitionVersionRepository;
import com.deepcommerce.saga.domain.repository.SagaInstanceRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Versioned governance lifecycle for Saga definitions:
 * save (DRAFT) -> validate (VALIDATED) -> approve (APPROVED, SoD) -> prepare/preview (PREPARED)
 * -> activate (ACTIVE, atomic runtime switch) -> rollback / safe deactivate.
 * Draft writes never alter the live runtime registry or the active saga_definitions snapshot.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SagaDefinitionGovernanceService {

    public static final String STATUS_DRAFT = "DRAFT";
    public static final String STATUS_VALIDATED = "VALIDATED";
    public static final String STATUS_APPROVED = "APPROVED";
    public static final String STATUS_PREPARED = "PREPARED";
    public static final String STATUS_ACTIVE = "ACTIVE";
    public static final String STATUS_SUPERSEDED = "SUPERSEDED";
    public static final String STATUS_INACTIVE = "INACTIVE";
    public static final String STATUS_ARCHIVED = "ARCHIVED";

    private static final List<String> ACTIVE_INSTANCE_STATUSES = List.of(
        "PENDING", "IN_PROGRESS", "PAUSED", "COMPENSATING", "FALLBACK"
    );

    private final SagaDefinitionRepository definitionRepository;
    private final SagaDefinitionVersionRepository versionRepository;
    private final SagaInstanceRepository instanceRepository;
    private final SagaDefinitionRegistry definitionRegistry;
    private final SagaDefinitionValidator validator;
    private final SagaQueryService queryService;
    private final SagaAuditPublisher auditPublisher;

    private final ObjectMapper yamlMapper = new ObjectMapper(new YAMLFactory());
    private final Object activationLock = new Object();

    // ------------------------------------------------------------------
    // Read APIs
    // ------------------------------------------------------------------

    @Transactional
    public List<Map<String, Object>> listDefinitions() {
        Set<String> types = new LinkedHashSet<>();
        for (SagaDefinitionEntity entity : definitionRepository.findAll()) {
            if (entity.getSagaType() != null) types.add(entity.getSagaType());
        }
        for (String type : versionRepository.findDistinctSagaTypes()) {
            if (type != null) types.add(type);
        }
        List<String> sorted = new ArrayList<>(types);
        sorted.sort(Comparator.naturalOrder());
        List<Map<String, Object>> result = new ArrayList<>();
        for (String type : sorted) {
            ensureBaseline(type);
            List<SagaDefinitionVersion> versions = versionRepository.findBySagaTypeOrderByVersionDesc(type);
            if (versions.isEmpty()) continue;
            SagaDefinitionVersion latest = versions.get(0);
            SagaDefinitionVersion active = findActive(versions);
            SagaDefinitionEntity entity = definitionRepository.findBySagaType(type).orElse(null);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", entity != null && entity.getId() != null ? entity.getId() : latest.getId());
            row.put("sagaType", type);
            row.put("sagaName", safeText(latest.getSagaName(), type));
            row.put("description", safeText(latest.getDescription(), ""));
            row.put("triggerEvents", safeText(latest.getTriggerEvents(), ""));
            row.put("keyField", safeText(latest.getKeyField(), ""));
            row.put("metadataVersion", latest.getMetadataVersion());
            row.put("version", latest.getVersion());
            row.put("status", latest.getStatus());
            row.put("active", definitionRegistry.contains(type));
            row.put("activeVersion", active != null ? active.getVersion() : null);
            row.put("activeInstanceCount", activeInstanceImpact(type).get("activeInstanceCount"));
            row.put("latestVersion", latest.getVersion());
            row.put("draftVersion", active == null || !Objects.equals(active.getId(), latest.getId())
                ? latest.getVersion() : null);
            row.put("createdAt", latest.getCreatedAt());
            row.put("updatedAt", latest.getUpdatedAt());
            row.put("createdBy", latest.getCreatedBy());
            row.put("updatedBy", latest.getUpdatedBy());
            result.add(row);
        }
        return result;
    }

    @Transactional
    public Map<String, Object> getDefinition(String type) {
        ensureBaseline(type);
        List<SagaDefinitionVersion> versions = versionRepository.findBySagaTypeOrderByVersionDesc(type);
        if (versions.isEmpty()) {
            throw SagaApiException.notFound("Saga definition not found: " + type);
        }
        SagaDefinitionVersion latest = versions.get(0);
        SagaDefinitionVersion active = findActive(versions);
        Map<String, Object> body = versionView(latest, true);
        body.put("active", definitionRegistry.contains(type));
        body.put("activeVersion", active != null ? active.getVersion() : null);
        body.put("latestVersion", latest.getVersion());
        body.put("status", latest.getStatus());
        if (active != null) {
            body.put("activeYamlContent", active.getYamlContent());
        }
        body.put("runtimeSource", active != null ? "DATABASE_ACTIVE_VERSION"
            : (definitionRegistry.contains(type) ? "CLASSPATH_BASELINE" : "NONE"));
        return body;
    }

    @Transactional
    public List<Map<String, Object>> listVersions(String type) {
        ensureBaseline(type);
        List<SagaDefinitionVersion> versions = versionRepository.findBySagaTypeOrderByVersionDesc(type);
        if (versions.isEmpty()) {
            throw SagaApiException.notFound("Saga definition not found: " + type);
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (SagaDefinitionVersion version : versions) {
            result.add(versionView(version, true));
        }
        return result;
    }

    @Transactional
    public Map<String, Object> impact(String type) {
        boolean hasEntity = definitionRepository.findBySagaType(type).isPresent();
        boolean hasVersions = !versionRepository.findBySagaTypeOrderByVersionDesc(type).isEmpty();
        if (!hasEntity && !hasVersions) {
            throw SagaApiException.notFound("Saga definition not found: " + type);
        }
        ensureBaseline(type);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("sagaType", type);
        body.putAll(activeInstanceImpact(type));
        body.put("runtimeActive", definitionRegistry.contains(type));
        SagaDefinitionVersion latest = versionRepository.findFirstBySagaTypeOrderByVersionDesc(type).orElse(null);
        SagaDefinitionVersion active = versionRepository
            .findFirstBySagaTypeAndStatusOrderByVersionDesc(type, STATUS_ACTIVE).orElse(null);
        body.put("latestVersion", latest != null ? latest.getVersion() : null);
        body.put("latestStatus", latest != null ? latest.getStatus() : null);
        body.put("activeVersion", active != null ? active.getVersion() : null);
        return body;
    }

    // ------------------------------------------------------------------
    // Draft / validation / dry-run
    // ------------------------------------------------------------------

    @Transactional
    public Map<String, Object> saveDraft(String type, String yamlContent, Map<String, Object> metadataOverrides,
                                         String actor) {
        String normalizedType = requireType(type);
        SagaDefinitionValidator.ValidationOutcome outcome = validator.validate(normalizedType, yamlContent,
            metadataOverrides);
        if (!outcome.isValid()) {
            throw validationFailure(normalizedType, null, outcome.getErrors());
        }
        ensureBaseline(normalizedType);
        int nextVersion = nextVersion(normalizedType);
        String effectiveActor = isBlank(actor) ? "anonymous" : actor.trim();
        SagaDefinitionValidator.Metadata metadata = outcome.getMetadata();
        SagaDefinitionVersion version = new SagaDefinitionVersion();
        version.setSagaType(normalizedType);
        version.setVersion(nextVersion);
        version.setStatus(STATUS_DRAFT);
        version.setSagaName(isBlank(metadata.getSagaName()) ? normalizedType : metadata.getSagaName());
        version.setDescription(metadata.getDescription());
        version.setTriggerEvents(metadata.getTriggerEvents());
        version.setKeyField(metadata.getKeyField());
        version.setMetadataVersion(metadata.getMetadataVersion());
        version.setYamlContent(yamlContent);
        version.setContentHash(sha256(yamlContent));
        version.setCreatedBy(effectiveActor);
        version.setUpdatedBy(effectiveActor);
        SagaDefinitionVersion saved = versionRepository.save(version);
        log.info("Saved saga definition draft: type={} version={} by={}", normalizedType, nextVersion, effectiveActor);
        Map<String, Object> body = versionView(saved, true);
        body.put("sagaType", normalizedType);
        body.put("draft", true);
        body.put("active", false);
        body.put("runtimeActive", definitionRegistry.contains(normalizedType));
        body.put("message", "Draft saved; live runtime definition was not modified");
        auditPublisher.publish("DRAFT_SAVED", normalizedType, effectiveActor, "SUCCESS", null,
                "version=" + saved.getVersion() + " hash=" + saved.getContentHash(), null);
        return body;
    }

    @Transactional
    public Map<String, Object> validatePreview(String type, String yamlContent, Map<String, Object> metadataOverrides) {
        String normalizedType = requireType(type);
        SagaDefinitionValidator.ValidationOutcome outcome = validator.validate(normalizedType, yamlContent,
            metadataOverrides);
        if (!outcome.isValid()) {
            throw validationFailure(normalizedType, null, outcome.getErrors());
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("sagaType", normalizedType);
        body.put("valid", true);
        body.put("errors", List.of());
        body.put("sagaName", outcome.getMetadata().getSagaName());
        body.put("description", outcome.getMetadata().getDescription());
        body.put("triggerEvents", outcome.getMetadata().getTriggerEvents());
        body.put("keyField", outcome.getMetadata().getKeyField());
        body.put("metadataVersion", outcome.getMetadata().getMetadataVersion());
        body.put("stepCount", outcome.getDefinition().getSteps().size());
        return body;
    }

    @Transactional
    public Map<String, Object> validate(String type, Integer versionNumber, String actor) {
        return validateVersion(type, versionNumber, actor);
    }

    @Transactional
    public Map<String, Object> validateVersion(String type, Integer versionNumber, String actor) {
        String normalizedType = requireType(type);
        SagaDefinitionVersion version = requireVersion(normalizedType, versionNumber);
        SagaDefinitionValidator.ValidationOutcome outcome = validator.validate(normalizedType, version.getYamlContent(),
            metadataOverrides(version));
        if (!outcome.isValid()) {
            throw validationFailure(normalizedType, version.getVersion(), outcome.getErrors());
        }
        if (STATUS_DRAFT.equals(version.getStatus())) {
            String effectiveActor = isBlank(actor) ? "anonymous" : actor.trim();
            version.setStatus(STATUS_VALIDATED);
            version.setValidatedBy(effectiveActor);
            version.setValidatedAt(LocalDateTime.now());
            version.setUpdatedBy(effectiveActor);
            version = versionRepository.save(version);
        } else if (!List.of(STATUS_VALIDATED, STATUS_APPROVED, STATUS_PREPARED, STATUS_ACTIVE)
            .contains(version.getStatus())) {
            throw SagaApiException.conflict(
                "Saga definition version " + version.getVersion() + " cannot be validated from status "
                    + version.getStatus(), Map.of("sagaType", normalizedType, "version", version.getVersion(),
                    "status", version.getStatus()));
        }
        Map<String, Object> body = versionView(version, false);
        body.put("valid", true);
        body.put("errors", List.of());
        return body;
    }

    @Transactional
    public Map<String, Object> dryRun(String type, Integer versionNumber, Map<String, Object> payload) {
        String normalizedType = requireType(type);
        SagaDefinitionVersion version = requireVersion(normalizedType, versionNumber);
        SagaDefinitionValidator.ValidationOutcome outcome = validator.validate(normalizedType, version.getYamlContent(),
            metadataOverrides(version));
        if (!outcome.isValid()) {
            throw validationFailure(normalizedType, version.getVersion(), outcome.getErrors());
        }
        SagaDryRunResponse dryRun = queryService.dryRun(outcome.getDefinition(), normalizedType, payload);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("sagaType", normalizedType);
        body.put("version", version.getVersion());
        body.put("status", version.getStatus());
        body.put("valid", true);
        body.put("errors", List.of());
        body.put("canProceed", dryRun.isCanProceed());
        body.put("predictedSteps", dryRun.getPredictedSteps());
        body.put("risks", dryRun.getRisks());
        return body;
    }

    // ------------------------------------------------------------------
    // Approval / prepare / activate
    // ------------------------------------------------------------------

    @Transactional
    public Map<String, Object> approve(String type, Integer versionNumber, String actor, String comment) {
        String normalizedType = requireType(type);
        if (isBlank(actor)) {
            throw SagaApiException.unauthorized("Authenticated approver identity is required");
        }
        String approver = actor.trim();
        SagaDefinitionVersion version = requireVersion(normalizedType, versionNumber);
        if (!STATUS_VALIDATED.equals(version.getStatus())) {
            throw SagaApiException.conflict(
                "Saga definition version must be VALIDATED before approval; current status " + version.getStatus(),
                Map.of("sagaType", normalizedType, "version", version.getVersion(), "status", version.getStatus()));
        }
        SagaDefinitionValidator.ValidationOutcome outcome = validator.validate(normalizedType, version.getYamlContent(),
            metadataOverrides(version));
        if (!outcome.isValid()) {
            throw validationFailure(normalizedType, version.getVersion(), outcome.getErrors());
        }
        if (approver.equals(version.getCreatedBy())) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("sagaType", normalizedType);
            details.put("version", version.getVersion());
            details.put("createdBy", version.getCreatedBy());
            details.put("approver", approver);
            throw SagaApiException.forbidden(
                "Separation of duties violation: saga definition creator cannot approve their own draft", details);
        }
        version.setStatus(STATUS_APPROVED);
        version.setApprovedBy(approver);
        version.setApprovedAt(LocalDateTime.now());
        version.setApprovalComment(comment);
        version.setUpdatedBy(approver);
        SagaDefinitionVersion saved = versionRepository.save(version);
        log.info("Approved saga definition: type={} version={} by={}", normalizedType, saved.getVersion(), approver);
        auditPublisher.publish("APPROVED", normalizedType, approver, "SUCCESS", STATUS_VALIDATED,
                "version=" + saved.getVersion() + " status=" + saved.getStatus(), null);
        return versionView(saved, true);
    }

    @Transactional
    public Map<String, Object> prepare(String type, Integer versionNumber, String actor, Map<String, Object> payload) {
        String normalizedType = requireType(type);
        String effectiveActor = isBlank(actor) ? "anonymous" : actor.trim();
        SagaDefinitionVersion version = requireVersion(normalizedType, versionNumber);
        if (!List.of(STATUS_APPROVED, STATUS_PREPARED).contains(version.getStatus())) {
            throw SagaApiException.conflict(
                "Saga definition version must be APPROVED before prepare; current status " + version.getStatus(),
                Map.of("sagaType", normalizedType, "version", version.getVersion(), "status", version.getStatus()));
        }
        SagaDefinitionValidator.ValidationOutcome outcome = validator.validate(normalizedType, version.getYamlContent(),
            metadataOverrides(version));
        if (!outcome.isValid()) {
            throw validationFailure(normalizedType, version.getVersion(), outcome.getErrors());
        }
        SagaDryRunResponse dryRun = queryService.dryRun(outcome.getDefinition(), normalizedType, payload);
        if (STATUS_APPROVED.equals(version.getStatus())) {
            version.setStatus(STATUS_PREPARED);
            version.setUpdatedBy(effectiveActor);
            version = versionRepository.save(version);
        }
        SagaDefinitionVersion active = versionRepository
            .findFirstBySagaTypeAndStatusOrderByVersionDesc(normalizedType, STATUS_ACTIVE).orElse(null);
        Map<String, Object> body = versionView(version, false);
        body.put("prepared", true);
        body.put("canProceed", dryRun.isCanProceed());
        body.put("predictedSteps", dryRun.getPredictedSteps());
        body.put("risks", dryRun.getRisks());
        body.put("activeVersion", active != null ? active.getVersion() : null);
        body.put("changedFromActive", active == null || !Objects.equals(active.getYamlContent(), version.getYamlContent()));
        body.putAll(activeInstanceImpact(normalizedType));
        auditPublisher.publish("PREPARED", normalizedType, effectiveActor, "SUCCESS",
                "version=" + version.getVersion() + " status=" + version.getStatus(),
                "canProceed=" + dryRun.isCanProceed(), null);
        return body;
    }

    @Transactional
    public Map<String, Object> activate(String type, Integer versionNumber, String actor) {
        String normalizedType = requireType(type);
        String effectiveActor = isBlank(actor) ? "anonymous" : actor.trim();
        synchronized (activationLock) {
            SagaDefinitionVersion version = requireVersion(normalizedType, versionNumber);
            if (STATUS_ACTIVE.equals(version.getStatus())) {
                Map<String, Object> current = versionView(version, true);
                current.put("active", true);
                current.put("alreadyActive", true);
                current.put("previousActiveVersion", null);
                return current;
            }
            if (!STATUS_PREPARED.equals(version.getStatus())) {
                throw SagaApiException.conflict(
                    "Saga definition version must be PREPARED before activation; current status "
                        + version.getStatus(),
                    Map.of("sagaType", normalizedType, "version", version.getVersion(), "status", version.getStatus()));
            }
            SagaDefinitionValidator.ValidationOutcome outcome = validator.validate(normalizedType,
                version.getYamlContent(), metadataOverrides(version));
            if (!outcome.isValid()) {
                throw validationFailure(normalizedType, version.getVersion(), outcome.getErrors());
            }

            ensureBaseline(normalizedType);
            List<SagaDefinitionVersion> actives = versionRepository
                .findBySagaTypeAndStatusOrderByVersionDesc(normalizedType, STATUS_ACTIVE);
            Integer previousActiveVersion = null;
            for (SagaDefinitionVersion active : actives) {
                if (Objects.equals(active.getId(), version.getId())) continue;
                if (previousActiveVersion == null) previousActiveVersion = active.getVersion();
                active.setStatus(STATUS_SUPERSEDED);
                active.setSupersededAt(LocalDateTime.now());
                active.setUpdatedBy(effectiveActor);
                versionRepository.save(active);
            }

            version.setStatus(STATUS_ACTIVE);
            version.setActivatedBy(effectiveActor);
            version.setActivatedAt(LocalDateTime.now());
            version.setSupersededAt(null);
            version.setUpdatedBy(effectiveActor);
            SagaDefinitionVersion savedVersion = versionRepository.save(version);

            upsertActiveDefinitionEntity(normalizedType, savedVersion, effectiveActor);
            YamlSagaDefinition runtimeDef = parseRuntimeDefinition(normalizedType, savedVersion.getYamlContent());
            afterCommit(() -> definitionRegistry.activateDefinition(normalizedType, runtimeDef));

            log.info("Activated saga definition: type={} version={} previousActive={} by={}",
                normalizedType, savedVersion.getVersion(), previousActiveVersion, effectiveActor);
            auditPublisher.publish("ACTIVATED", normalizedType, effectiveActor, "SUCCESS",
                    "previousActive=" + previousActiveVersion, "version=" + savedVersion.getVersion(), null);
            Map<String, Object> body = versionView(savedVersion, true);
            body.put("active", true);
            body.put("activeVersion", savedVersion.getVersion());
            body.put("previousActiveVersion", previousActiveVersion);
            body.put("runtimeSource", "DATABASE_ACTIVE_VERSION");
            return body;
        }
    }

    @Transactional
    public Map<String, Object> rollback(String type, Integer targetVersion, String actor) {
        String normalizedType = requireType(type);
        String effectiveActor = isBlank(actor) ? "anonymous" : actor.trim();
        synchronized (activationLock) {
            ensureBaseline(normalizedType);
            List<SagaDefinitionVersion> versions = versionRepository.findBySagaTypeOrderByVersionDesc(normalizedType);
            if (versions.isEmpty()) {
                throw SagaApiException.notFound("Saga definition not found: " + normalizedType);
            }
            SagaDefinitionVersion currentActive = findActive(versions);
            if (currentActive == null) {
                throw SagaApiException.conflict("No active saga definition to rollback for type " + normalizedType,
                    Map.of("sagaType", normalizedType));
            }
            SagaDefinitionVersion target;
            if (targetVersion != null) {
                target = versionRepository.findBySagaTypeAndVersion(normalizedType, targetVersion)
                    .orElseThrow(() -> SagaApiException.notFound(
                        "Saga definition version not found: " + normalizedType + " v" + targetVersion));
                if (Objects.equals(target.getId(), currentActive.getId())) {
                    throw SagaApiException.conflict(
                        "Saga definition version " + targetVersion + " is already ACTIVE",
                        Map.of("sagaType", normalizedType, "version", targetVersion));
                }
                if (!List.of(STATUS_ACTIVE, STATUS_SUPERSEDED, STATUS_INACTIVE).contains(target.getStatus())) {
                    throw SagaApiException.conflict(
                        "Rollback target must be a previously published version; status " + target.getStatus(),
                        Map.of("sagaType", normalizedType, "version", targetVersion, "status", target.getStatus()));
                }
            } else {
                target = versionRepository
                    .findFirstBySagaTypeAndStatusOrderByVersionDesc(normalizedType, STATUS_SUPERSEDED)
                    .orElseThrow(() -> SagaApiException.conflict(
                        "No previous version available for rollback of " + normalizedType,
                        Map.of("sagaType", normalizedType, "activeVersion", currentActive.getVersion())));
            }
            SagaDefinitionValidator.ValidationOutcome outcome = validator.validate(normalizedType,
                target.getYamlContent(), metadataOverrides(target));
            if (!outcome.isValid()) {
                throw validationFailure(normalizedType, target.getVersion(), outcome.getErrors());
            }

            currentActive.setStatus(STATUS_SUPERSEDED);
            currentActive.setSupersededAt(LocalDateTime.now());
            currentActive.setUpdatedBy(effectiveActor);
            versionRepository.save(currentActive);

            int nextVersion = nextVersion(normalizedType);
            SagaDefinitionVersion rollbackVersion = new SagaDefinitionVersion();
            rollbackVersion.setSagaType(normalizedType);
            rollbackVersion.setVersion(nextVersion);
            rollbackVersion.setStatus(STATUS_ACTIVE);
            rollbackVersion.setSagaName(target.getSagaName());
            rollbackVersion.setDescription(target.getDescription());
            rollbackVersion.setTriggerEvents(target.getTriggerEvents());
            rollbackVersion.setKeyField(target.getKeyField());
            rollbackVersion.setMetadataVersion(target.getMetadataVersion());
            rollbackVersion.setYamlContent(target.getYamlContent());
            rollbackVersion.setContentHash(target.getContentHash() != null ? target.getContentHash()
                : sha256(target.getYamlContent()));
            rollbackVersion.setCreatedBy(effectiveActor);
            rollbackVersion.setUpdatedBy(effectiveActor);
            rollbackVersion.setValidatedBy(target.getValidatedBy());
            rollbackVersion.setValidatedAt(target.getValidatedAt());
            rollbackVersion.setApprovedBy(target.getApprovedBy());
            rollbackVersion.setApprovedAt(target.getApprovedAt());
            rollbackVersion.setApprovalComment("Rollback to version " + target.getVersion());
            rollbackVersion.setActivatedBy(effectiveActor);
            rollbackVersion.setActivatedAt(LocalDateTime.now());
            rollbackVersion.setRollbackOfVersion(target.getVersion());
            SagaDefinitionVersion saved = versionRepository.save(rollbackVersion);

            upsertActiveDefinitionEntity(normalizedType, saved, effectiveActor);
            YamlSagaDefinition runtimeDef = parseRuntimeDefinition(normalizedType, saved.getYamlContent());
            afterCommit(() -> definitionRegistry.activateDefinition(normalizedType, runtimeDef));

            log.info("Rolled back saga definition: type={} from v{} to v{} as new v{} by={}",
                normalizedType, currentActive.getVersion(), target.getVersion(), saved.getVersion(), effectiveActor);
            auditPublisher.publish("ROLLED_BACK", normalizedType, effectiveActor, "SUCCESS",
                    "active=" + currentActive.getVersion(),
                    "target=" + target.getVersion() + " active=" + saved.getVersion(), null);
            Map<String, Object> body = versionView(saved, true);
            body.put("active", true);
            body.put("activeVersion", saved.getVersion());
            body.put("rolledBackToVersion", target.getVersion());
            body.put("previousActiveVersion", currentActive.getVersion());
            body.put("runtimeSource", "DATABASE_ACTIVE_VERSION");
            return body;
        }
    }

    /**
     * Discards an unpublished draft/validated version by archiving it. Approved/prepared/active
     * versions cannot be discarded here so approval evidence is never silently erased.
     */
    @Transactional
    public Map<String, Object> discardDraft(String type, Integer versionNumber, String actor, String reason) {
        String normalizedType = requireType(type);
        String effectiveActor = isBlank(actor) ? "anonymous" : actor.trim();
        SagaDefinitionVersion version = requireVersion(normalizedType, versionNumber);
        if (!List.of(STATUS_DRAFT, STATUS_VALIDATED).contains(version.getStatus())) {
            throw SagaApiException.conflict(
                "Only DRAFT or VALIDATED versions can be discarded; current status " + version.getStatus(),
                Map.of("sagaType", normalizedType, "version", version.getVersion(), "status", version.getStatus()));
        }
        version.setStatus(STATUS_ARCHIVED);
        version.setSupersededAt(LocalDateTime.now());
        version.setUpdatedBy(effectiveActor);
        if (!isBlank(reason)) {
            version.setApprovalComment("Discarded: " + reason.trim());
        }
        SagaDefinitionVersion saved = versionRepository.save(version);
        Map<String, Object> body = versionView(saved, false);
        body.put("discarded", true);
        body.put("message", "Draft version " + saved.getVersion() + " archived");
        auditPublisher.publish("DRAFT_DISCARDED", normalizedType, effectiveActor, "SUCCESS",
                "version=" + saved.getVersion(), "status=ARCHIVED", null);
        return body;
    }

    // ------------------------------------------------------------------
    // Deactivate / delete with impact protection and baseline preservation
    // ------------------------------------------------------------------

    @Transactional
    public Map<String, Object> deactivate(String type, String actor) {
        String normalizedType = requireType(type);
        String effectiveActor = isBlank(actor) ? "anonymous" : actor.trim();
        synchronized (activationLock) {
            ensureBaseline(normalizedType);
            List<SagaDefinitionVersion> versions = versionRepository.findBySagaTypeOrderByVersionDesc(normalizedType);
            Optional<SagaDefinitionEntity> entityOpt = definitionRepository.findBySagaType(normalizedType);
            if (versions.isEmpty() && entityOpt.isEmpty()) {
                throw SagaApiException.notFound("Saga definition not found: " + normalizedType);
            }

            Map<String, Object> impact = activeInstanceImpact(normalizedType);
            long activeInstances = ((Number) impact.get("activeInstanceCount")).longValue();
            if (activeInstances > 0) {
                Map<String, Object> details = new LinkedHashMap<>();
                details.put("sagaType", normalizedType);
                details.putAll(impact);
                throw SagaApiException.conflict(
                    "Cannot deactivate saga definition " + normalizedType + ": " + activeInstances
                        + " active saga instance(s) still depend on it",
                    details);
            }

            if (versions.isEmpty()) {
                throw SagaApiException.notFound("Saga definition not found: " + normalizedType);
            }
            SagaDefinitionVersion currentActive = findActive(versions);
            if (currentActive == null) {
                int archived = 0;
                for (SagaDefinitionVersion version : versions) {
                    if (!STATUS_ARCHIVED.equals(version.getStatus())) {
                        version.setStatus(STATUS_ARCHIVED);
                        version.setUpdatedBy(effectiveActor);
                        version.setUpdatedAt(LocalDateTime.now());
                        versionRepository.save(version);
                        archived++;
                    }
                }
                Map<String, Object> body = new LinkedHashMap<>();
                body.put("sagaType", normalizedType);
                body.put("status", "ARCHIVED");
                body.put("archivedVersionCount", archived);
                body.put("active", definitionRegistry.contains(normalizedType));
                body.put("activeVersion", null);
                body.put("message", "No active DB-managed version existed; draft versions were archived");
                auditPublisher.publish("DEACTIVATED", normalizedType, effectiveActor, "SUCCESS",
                        "activeVersion=null", "status=ARCHIVED", null);
                return body;
            }

            List<SagaDefinitionVersion> superseded = versionRepository
                .findBySagaTypeAndStatusOrderByVersionDesc(normalizedType, STATUS_SUPERSEDED);
            SagaDefinitionVersion previous = superseded.stream()
                .filter(v -> !Objects.equals(v.getId(), currentActive.getId()))
                .findFirst().orElse(null);
            if (previous != null) {
                currentActive.setStatus(STATUS_INACTIVE);
                currentActive.setSupersededAt(LocalDateTime.now());
                currentActive.setUpdatedBy(effectiveActor);
                versionRepository.save(currentActive);

                previous.setStatus(STATUS_ACTIVE);
                previous.setSupersededAt(null);
                previous.setActivatedBy(effectiveActor);
                previous.setActivatedAt(LocalDateTime.now());
                previous.setUpdatedBy(effectiveActor);
                SagaDefinitionVersion restored = versionRepository.save(previous);

                upsertActiveDefinitionEntity(normalizedType, restored, effectiveActor);
                YamlSagaDefinition runtimeDef = parseRuntimeDefinition(normalizedType, restored.getYamlContent());
                afterCommit(() -> definitionRegistry.activateDefinition(normalizedType, runtimeDef));

                Map<String, Object> body = new LinkedHashMap<>();
                body.put("sagaType", normalizedType);
                body.put("status", "DEACTIVATED");
                body.put("deactivatedVersion", currentActive.getVersion());
                body.put("active", true);
                body.put("activeVersion", restored.getVersion());
                body.put("restored", "PREVIOUS_VERSION");
                body.put("message", "Deactivated version " + currentActive.getVersion()
                    + " and restored previous baseline version " + restored.getVersion());
                auditPublisher.publish("DEACTIVATED", normalizedType, effectiveActor, "SUCCESS",
                        "active=" + currentActive.getVersion(), "restored=" + restored.getVersion(), null);
                return body;
            }

            if (!definitionRegistry.hasBaseline(normalizedType)) {
                Map<String, Object> details = new LinkedHashMap<>();
                details.put("sagaType", normalizedType);
                details.put("activeVersion", currentActive.getVersion());
                details.putAll(impact);
                throw SagaApiException.conflict(
                    "Cannot deactivate last valid saga definition " + normalizedType
                        + ": no previous version or classpath baseline exists to preserve runtime behaviour",
                    details);
            }

            currentActive.setStatus(STATUS_INACTIVE);
            currentActive.setSupersededAt(LocalDateTime.now());
            currentActive.setUpdatedBy(effectiveActor);
            versionRepository.save(currentActive);

            SagaDefinitionEntity entity = entityOpt.orElseGet(() -> {
                SagaDefinitionEntity created = new SagaDefinitionEntity();
                created.setSagaType(normalizedType);
                created.setCreatedBy(effectiveActor);
                return created;
            });
            entity.setActive(false);
            entity.setUpdatedBy(effectiveActor);
            definitionRepository.save(entity);
            afterCommit(() -> definitionRegistry.restoreBaseline(normalizedType));

            Map<String, Object> body = new LinkedHashMap<>();
            body.put("sagaType", normalizedType);
            body.put("status", "DEACTIVATED");
            body.put("deactivatedVersion", currentActive.getVersion());
            body.put("active", true);
            body.put("activeVersion", null);
            body.put("restored", "CLASSPATH_BASELINE");
            body.put("message", "Deactivated database override; classpath baseline restored at runtime");
            auditPublisher.publish("DEACTIVATED", normalizedType, effectiveActor, "SUCCESS",
                    "active=" + currentActive.getVersion(), "restored=CLASSPATH_BASELINE", null);
            return body;
        }
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private Map<String, Object> activeInstanceImpact(String type) {
        Map<String, Object> impact = new LinkedHashMap<>();
        long total = 0;
        Map<String, Long> byStatus = new LinkedHashMap<>();
        for (String status : ACTIVE_INSTANCE_STATUSES) {
            long count = instanceRepository.countBySagaTypeAndStatusIn(type, List.of(status));
            if (count > 0) byStatus.put(status, count);
            total += count;
        }
        impact.put("activeInstanceCount", total);
        impact.put("activeInstancesByStatus", byStatus);
        impact.put("safeToDeactivate", total == 0);
        return impact;
    }

    private String requireType(String type) {
        if (type == null || type.isBlank()) {
            throw new SagaApiException(org.springframework.http.HttpStatus.BAD_REQUEST, "400",
                "Saga type is required");
        }
        return type.trim();
    }

    private SagaDefinitionVersion requireVersion(String type, Integer versionNumber) {
        ensureBaseline(type);
        Optional<SagaDefinitionVersion> found = versionNumber != null
            ? versionRepository.findBySagaTypeAndVersion(type, versionNumber)
            : versionRepository.findFirstBySagaTypeOrderByVersionDesc(type);
        return found.orElseThrow(() -> SagaApiException.notFound(versionNumber != null
            ? "Saga definition version not found: " + type + " v" + versionNumber
            : "Saga definition not found: " + type));
    }

    private void ensureBaseline(String type) {
        if (versionRepository.existsBySagaType(type)) return;
        Optional<SagaDefinitionEntity> entityOpt = definitionRepository.findBySagaType(type);
        if (entityOpt.isEmpty()) return;
        SagaDefinitionEntity entity = entityOpt.get();
        if (entity.getYamlContent() == null || entity.getYamlContent().isBlank()) return;
        SagaDefinitionVersion baseline = new SagaDefinitionVersion();
        baseline.setSagaType(type);
        baseline.setVersion(entity.getVersion() != null && entity.getVersion() > 0 ? entity.getVersion() : 1);
        baseline.setStatus(Boolean.TRUE.equals(entity.getActive()) ? STATUS_ACTIVE : STATUS_INACTIVE);
        String yaml = entity.getYamlContent();
        baseline.setYamlContent(yaml);
        baseline.setContentHash(sha256(yaml));
        baseline.setSagaName(safeText(metadataFromYaml(yaml, "name", "type"), safeText(entity.getSagaName(), type)));
        baseline.setDescription(safeText(metadataFromYaml(yaml, "description", null), entity.getDescription()));
        baseline.setTriggerEvents(metadataFromYaml(yaml, "trigger", null));
        baseline.setKeyField(metadataFromYaml(yaml, "key", null));
        baseline.setMetadataVersion(metadataFromYaml(yaml, "version", null));
        baseline.setCreatedBy(isBlank(entity.getCreatedBy()) ? "system" : entity.getCreatedBy());
        baseline.setUpdatedBy(isBlank(entity.getUpdatedBy()) ? baseline.getCreatedBy() : entity.getUpdatedBy());
        baseline.setCreatedAt(entity.getCreatedAt());
        baseline.setUpdatedAt(entity.getUpdatedAt());
        if (STATUS_ACTIVE.equals(baseline.getStatus())) {
            baseline.setActivatedBy(baseline.getUpdatedBy());
            baseline.setActivatedAt(entity.getUpdatedAt() != null ? entity.getUpdatedAt() : LocalDateTime.now());
        }
        versionRepository.save(baseline);
    }

    private int nextVersion(String type) {
        int maxVersion = versionRepository.findMaxVersion(type) == null ? 0 : versionRepository.findMaxVersion(type);
        Optional<SagaDefinitionEntity> entity = definitionRepository.findBySagaType(type);
        if (entity.isPresent() && entity.get().getVersion() != null) {
            maxVersion = Math.max(maxVersion, entity.get().getVersion());
        }
        return maxVersion + 1;
    }

    private Map<String, Object> metadataOverrides(SagaDefinitionVersion version) {
        Map<String, Object> overrides = new LinkedHashMap<>();
        if (version.getSagaName() != null) overrides.put("name", version.getSagaName());
        if (version.getTriggerEvents() != null) overrides.put("trigger", version.getTriggerEvents());
        if (version.getKeyField() != null) overrides.put("key", version.getKeyField());
        if (version.getDescription() != null) overrides.put("description", version.getDescription());
        if (version.getMetadataVersion() != null) overrides.put("version", version.getMetadataVersion());
        return overrides;
    }

    private void upsertActiveDefinitionEntity(String type, SagaDefinitionVersion version, String actor) {
        SagaDefinitionEntity entity = definitionRepository.findBySagaType(type).orElseGet(() -> {
            SagaDefinitionEntity created = new SagaDefinitionEntity();
            created.setSagaType(type);
            created.setCreatedBy(actor);
            return created;
        });
        entity.setSagaName(isBlank(version.getSagaName()) ? type : version.getSagaName());
        entity.setDescription(version.getDescription());
        entity.setYamlContent(version.getYamlContent());
        entity.setVersion(version.getVersion());
        entity.setActive(true);
        entity.setUpdatedBy(actor);
        definitionRepository.save(entity);
    }

    private YamlSagaDefinition parseRuntimeDefinition(String type, String yamlContent) {
        try {
            YamlSagaDefinition def = yamlMapper.readValue(yamlContent, YamlSagaDefinition.class);
            def.setEffectiveType(type);
            if (def.getSteps().isEmpty()) {
                throw new IllegalArgumentException("Definition has no steps");
            }
            return def;
        } catch (Exception e) {
            throw new SagaApiException(org.springframework.http.HttpStatus.BAD_REQUEST, "400",
                "Parsed definition cannot be loaded at runtime: " + e.getMessage());
        }
    }

    private SagaDefinitionVersion findActive(List<SagaDefinitionVersion> versions) {
        for (SagaDefinitionVersion version : versions) {
            if (STATUS_ACTIVE.equals(version.getStatus())) return version;
        }
        return null;
    }

    private Map<String, Object> versionView(SagaDefinitionVersion version, boolean includeYaml) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", version.getId());
        body.put("sagaType", version.getSagaType());
        body.put("version", version.getVersion());
        body.put("status", version.getStatus());
        body.put("active", STATUS_ACTIVE.equals(version.getStatus()));
        String sagaName = safeText(version.getSagaName(), version.getSagaType());
        body.put("sagaName", sagaName);
        body.put("name", sagaName);
        body.put("description", version.getDescription());
        body.put("triggerEvents", version.getTriggerEvents());
        body.put("trigger", splitTrigger(version.getTriggerEvents()));
        body.put("keyField", version.getKeyField());
        body.put("key", version.getKeyField());
        body.put("metadataVersion", version.getMetadataVersion());
        body.put("yamlVersion", version.getMetadataVersion());
        body.put("contentHash", version.getContentHash());
        body.put("createdBy", version.getCreatedBy());
        body.put("createdAt", version.getCreatedAt());
        body.put("updatedBy", version.getUpdatedBy());
        body.put("updatedAt", version.getUpdatedAt());
        body.put("validatedBy", version.getValidatedBy());
        body.put("validatedAt", version.getValidatedAt());
        body.put("approvedBy", version.getApprovedBy());
        body.put("approvedAt", version.getApprovedAt());
        body.put("approvalComment", version.getApprovalComment());
        body.put("activatedBy", version.getActivatedBy());
        body.put("activatedAt", version.getActivatedAt());
        body.put("supersededAt", version.getSupersededAt());
        body.put("rollbackOfVersion", version.getRollbackOfVersion());
        if (includeYaml) {
            body.put("yamlContent", version.getYamlContent());
        }
        return body;
    }

    private SagaApiException validationFailure(String type, Integer version,
                                               List<SagaDefinitionValidator.ValidationError> errors) {
        String first = errors == null || errors.isEmpty() ? "invalid definition"
            : errors.get(0).getField() + ": " + errors.get(0).getMessage();
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("valid", false);
        details.put("errorCode", "VALIDATION_FAILED");
        details.put("sagaType", type);
        if (version != null) details.put("version", version);
        details.put("errors", errors == null ? List.of() : errors);
        return SagaApiException.badRequest("Saga definition validation failed - " + first, details);
    }

    private String metadataFromYaml(String yaml, String field, String fallbackField) {
        try {
            JsonNode root = yamlMapper.readTree(yaml);
            if (root == null || !root.isObject()) return null;
            JsonNode node = root.get(field);
            if ((node == null || node.isNull()) && fallbackField != null) {
                node = root.get(fallbackField);
            }
            if (node == null || node.isNull()) return null;
            if (node.isArray()) {
                List<String> values = new ArrayList<>();
                node.forEach(item -> {
                    if (item != null && !item.isNull()) {
                        String text = item.asText("").trim();
                        if (!text.isEmpty()) values.add(text);
                    }
                });
                return String.join(",", values);
            }
            String text = node.asText("").trim();
            return text.isEmpty() ? null : text;
        } catch (Exception e) {
            return null;
        }
    }

    private void afterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }

    private static String sha256(String content) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(content.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            return null;
        }
    }

    private static List<String> splitTrigger(String triggerEvents) {
        if (triggerEvents == null || triggerEvents.isBlank()) return List.of();
        List<String> values = new ArrayList<>();
        for (String part : triggerEvents.split(",")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) values.add(trimmed);
        }
        return values;
    }

    private static String safeText(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
