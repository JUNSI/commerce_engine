package com.deepcommerce.configuration.application.service;

import com.deepcommerce.configuration.application.service.ApprovalAuthority.*;
import com.deepcommerce.configuration.domain.entity.ApprovalInstance;
import com.deepcommerce.configuration.domain.entity.ApprovalStep;
import com.deepcommerce.configuration.domain.repository.ApprovalInstanceRepository;
import com.deepcommerce.configuration.domain.repository.ApprovalStepRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ApprovalService {
    private static final String TARGET = "CONFIG_DRAFT";
    private final ApprovalInstanceRepository instanceRepository;
    private final ApprovalStepRepository stepRepository;
    private final ObjectProvider<ApprovalAuthority> authorities;

    @Transactional
    public ApprovalInstance submit(String authorization, long draftId, long expectedDraftVersion, String reason) {
        var access = access(authorization, draftId, Operation.SUBMIT);
        var revision = access.revision();
        if (revision.draftVersion() != expectedDraftVersion) throw conflict();
        for (var stage : revision.stages()) {
            if (access.subject().equals(stage.assignee())) throw denied();
        }
        var now = LocalDateTime.now(ZoneOffset.UTC);
        var target = targetKey(revision);
        // The authority holds the draft lock even when no approval row exists yet.
        for (var pending : instanceRepository.findByTargetTypeAndTargetIdAndStatus(TARGET, target, "PENDING")) {
            boolean expired = pending.getExpiresAt() == null || !pending.getExpiresAt().isAfter(now);
            if (!expired && binding(revision, pending.getInitiator()).equals(pending.getLockKey())) throw conflict();
            pending.setStatus(expired ? "EXPIRED" : "SUPERSEDED");
            pending.setCompletedAt(now);
        }
        var instance = new ApprovalInstance();
        instance.setInstanceNo("APR" + UUID.randomUUID().toString().replace("-", "").substring(0, 29));
        instance.setChainCode(revision.chain());
        instance.setTargetType(TARGET);
        instance.setTargetId(target);
        instance.setInitiator(access.subject());
        instance.setStartedAt(now);
        instance.setExpiresAt(now.plusHours(72));
        instance.setLockKey(binding(revision, access.subject()));
        instance.setReason(reason);
        instance.setTotalSteps(revision.stages().size());
        instance.setSodChecked(true);
        var saved = instanceRepository.save(instance);
        for (int i = 0; i < revision.stages().size(); i++) {
            var stage = revision.stages().get(i);
            var step = new ApprovalStep();
            step.setInstanceId(saved.getId());
            step.setStepOrder(i);
            step.setRole(stage.role());
            step.setAssignee(stage.assignee());
            step.setStatus(i == 0 ? "PENDING" : "WAITING");
            if (i == 0) step.setDueAt(now.plusHours(stage.timeoutHours()));
            stepRepository.save(step);
        }
        return saved;
    }

    @Transactional
    public ApprovalInstance decide(String authorization, long draftId, String number, int expectedStep,
                                   Operation action, String delegatee, String comment) {
        if (action != Operation.APPROVE && action != Operation.REJECT && action != Operation.DELEGATE) throw denied();
        var access = access(authorization, draftId, action);
        var instance = locked(access.revision(), number);
        if (!"PENDING".equals(instance.getStatus()) || !Objects.equals(instance.getCurrentStep(), expectedStep)
                || expectedStep < 0 || expectedStep >= instance.getTotalSteps()
                || instance.getCompletedAt() != null || instance.getResult() != null) throw conflict();
        var actor = access.subject();
        if (actor.equals(instance.getInitiator())) throw denied();
        var steps = checkedSteps(instance, access.revision(), expectedStep);
        var step = steps.get(expectedStep);
        var stage = access.revision().stages().get(expectedStep);
        // Lock waits count against both deadlines.
        var now = LocalDateTime.now(ZoneOffset.UTC);
        if (!step.getDueAt().isAfter(now) || !instance.getExpiresAt().isAfter(now)) throw conflict();
        var assigned = step.getDelegatee() == null ? stage.assignee() : step.getDelegatee();
        if (!access.roles().contains(stage.role()) || (assigned != null && !assigned.equals(actor))) throw denied();
        if (action == Operation.DELEGATE) {
            if (step.getDelegatee() != null || !identifier(delegatee) || actor.equals(delegatee)
                    || delegatee.equals(instance.getInitiator())
                    || !access.delegates().contains(new Delegation(delegatee, stage.role()))) throw denied();
            step.setDelegatee(delegatee);
            return instance;
        }
        if (delegatee != null) throw denied();
        String outcome = action == Operation.APPROVE ? "APPROVED" : "REJECTED";
        step.setAssignee(actor);
        step.setAction(outcome);
        step.setStatus(outcome);
        step.setComment(comment);
        step.setDecidedAt(now);
        int next = expectedStep + 1;
        if (action == Operation.REJECT || next == steps.size()) {
            instance.setStatus(outcome);
            instance.setCompletedAt(now);
            instance.setResult(outcome);
        } else {
            var following = steps.get(next);
            if (!Objects.equals(following.getStepOrder(), next) || !"WAITING".equals(following.getStatus())) throw conflict();
            instance.setCurrentStep(next);
            following.setStatus("PENDING");
            following.setDueAt(now.plusHours(access.revision().stages().get(next).timeoutHours()));
        }
        return instance;
    }

    /** Must share the publisher's transaction, so the locked revision cannot change between check and use. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void requirePublishable(String authorization, long draftId, String number) {
        verifiedPublication(authorization, draftId, number);
    }

    /** Compare every shared release field under the same locks as the completed approval chain. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void requirePublishable(String authorization, Publication candidate) {
        if (candidate == null) throw denied();
        var access = verifiedPublication(authorization, candidate.draftId(), candidate.approval());
        var revision = access.revision();
        if (!access.subject().equals(candidate.subject()) || !revision.tenant().equals(candidate.tenant())
                || !revision.maison().equals(candidate.maison())) throw denied();
        String baseline = candidate.baseline();
        if (baseline != null && !sha256(baseline)) throw conflict();
        if (revision.draftVersion() != candidate.draftVersion()
                || !revision.contentSha256().equals(candidate.contentSha256())
                || !revision.validationSha256().equals(candidate.validationSha256())
                || !revision.baseline().equals(baseline == null ? ApprovalAuthority.INITIAL_BASELINE : baseline)) {
            throw conflict();
        }
    }

    private Access verifiedPublication(String authorization, long draftId, String number) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isCurrentTransactionReadOnly()) throw denied();
        var publisher = access(authorization, draftId, Operation.PUBLISH);
        var revision = publisher.revision();
        var instance = locked(revision, number);
        int count = revision.stages().size();
        if (!"APPROVED".equals(instance.getStatus()) || !"APPROVED".equals(instance.getResult())
                || !Objects.equals(instance.getCurrentStep(), count - 1) || instance.getCompletedAt() == null) {
            throw conflict();
        }
        var steps = checkedSteps(instance, revision, count);
        if (!instance.getCompletedAt().equals(steps.get(count - 1).getDecidedAt())) throw conflict();
        return publisher;
    }

    /** Lock in draft -> instance -> step order. The header alone is never evidence of a completed chain. */
    private List<ApprovalStep> checkedSteps(ApprovalInstance instance, Revision revision, int completed) {
        var steps = stepRepository.lockSteps(instance.getId());
        var opened = instance.getStartedAt();
        var expires = instance.getExpiresAt();
        if (steps.size() != revision.stages().size() || opened == null || expires == null
                || !expires.isAfter(opened)) throw conflict();
        for (int i = 0; i < steps.size(); i++) {
            var stage = revision.stages().get(i);
            var step = steps.get(i);
            if (!Objects.equals(step.getStepOrder(), i) || !stage.role().equals(step.getRole())
                    || instance.getInitiator().equals(stage.assignee())) throw conflict();
            if (i <= completed && !opened.plusHours(stage.timeoutHours()).equals(step.getDueAt())) throw conflict();
            if (i < completed) {
                var reviewer = step.getAssignee();
                var delegate = step.getDelegatee();
                var at = step.getDecidedAt();
                if (!"APPROVED".equals(step.getStatus()) || !"APPROVED".equals(step.getAction())
                        || !identifier(reviewer) || reviewer.equals(instance.getInitiator())
                        || (delegate != null && !delegate.equals(reviewer))
                        || (delegate == null && stage.assignee() != null && !stage.assignee().equals(reviewer))
                        || at == null || at.isBefore(opened) || !at.isBefore(step.getDueAt()) || !at.isBefore(expires)) {
                    throw conflict();
                }
                opened = at;
            } else {
                boolean current = i == completed;
                if (!(current ? "PENDING" : "WAITING").equals(step.getStatus())
                        || !Objects.equals(stage.assignee(), step.getAssignee())
                        || step.getAction() != null || step.getDecidedAt() != null
                        || (!current && (step.getDelegatee() != null || step.getDueAt() != null))) throw conflict();
            }
        }
        return steps;
    }

    private ApprovalInstance locked(Revision revision, String number) {
        if (number == null || number.isBlank()) throw denied();
        var instance = instanceRepository.findByInstanceNoAndTargetTypeAndTargetId(
                number, TARGET, targetKey(revision)).orElseThrow(ApprovalService::denied);
        if (!number.equals(instance.getInstanceNo()) || !identifier(instance.getInitiator())
                || !Boolean.TRUE.equals(instance.getSodChecked()) || !revision.chain().equals(instance.getChainCode())
                || !Objects.equals(instance.getTotalSteps(), revision.stages().size())
                || !binding(revision, instance.getInitiator()).equals(instance.getLockKey())) throw conflict();
        return instance;
    }

    private Access access(String authorization, long draftId, Operation action) {
        if (authorization == null || authorization.isBlank() || draftId <= 0) throw denied();
        var candidates = authorities.stream().limit(2).toList();
        if (candidates.size() != 1) throw new DcException(DcErrorCode.INTERNAL_ERROR, true);
        var access = candidates.get(0).authorizeAndLock(authorization, draftId, action).orElseThrow(ApprovalService::denied);
        var r = access.revision();
        if (!identifier(access.subject()) || r == null || r.draftId() != draftId || !identifier(r.tenant())
                || !identifier(r.maison()) || !identifier(r.chain()) || r.chain().length() > 32
                || r.draftVersion() < 0 || r.baseline() == null || r.baseline().isBlank() || !r.valid()
                || !sha256(r.contentSha256()) || !sha256(r.validationSha256()) || r.stages().isEmpty()) throw denied();
        for (var stage : r.stages()) {
            if (!identifier(stage.role()) || stage.role().length() > 32 || stage.timeoutHours() <= 0
                    || (stage.assignee() != null && !identifier(stage.assignee()))) throw denied();
        }
        return access;
    }

    private static boolean identifier(String value) {
        return value != null && !value.isBlank() && value.length() <= 64 && value.equals(value.strip())
                && !"*".equals(value) && value.codePoints().noneMatch(Character::isISOControl);
    }

    private static boolean sha256(String value) {
        return value != null && value.matches("[a-f0-9]{64}");
    }

    private static String targetKey(Revision revision) {
        var digest = digest();
        append(digest, revision.tenant(), revision.maison(), Long.toString(revision.draftId()));
        return HexFormat.of().formatHex(digest.digest());
    }

    private static MessageDigest digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static String binding(Revision r, String initiator) {
        var digest = digest();
        append(digest, r.tenant(), r.maison(), Long.toString(r.draftId()), Long.toString(r.draftVersion()),
                r.contentSha256(), r.baseline(), r.validationSha256(), r.chain(), initiator);
        for (var stage : r.stages()) {
            append(digest, stage.role(), Objects.requireNonNullElse(stage.assignee(), ""), Integer.toString(stage.timeoutHours()));
        }
        return "draft-v1:" + HexFormat.of().formatHex(digest.digest());
    }

    private static void append(MessageDigest digest, String... fields) {
        for (String field : fields) {
            byte[] bytes = field.getBytes(StandardCharsets.UTF_8);
            digest.update(ByteBuffer.allocate(4).putInt(bytes.length).array());
            digest.update(bytes);
        }
    }

    private static DcException denied() { return new DcException(DcErrorCode.FORBIDDEN); }
    private static DcException conflict() { return new DcException(DcErrorCode.CONFLICT); }
}
