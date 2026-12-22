package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.domain.registry.ServiceRegistryProposal;
import com.deepcommerce.adminbff.domain.registry.ServiceRegistryProposalRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Governed draft -> independent approval -> publish workflow for contracts/dependencies.yaml.
 * No single administrator can publish directly without an independent approval, and stale
 * proposals are rejected when the underlying registry changed after the draft was created.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ServiceRegistryGovernanceService {

    public static final String STATUS_PENDING = "PENDING_APPROVAL";
    public static final String STATUS_APPROVED = "APPROVED";
    public static final String STATUS_REJECTED = "REJECTED";
    public static final String STATUS_PUBLISHED = "PUBLISHED";
    public static final String STATUS_DISCARDED = "DISCARDED";

    private final ServiceRegistryProposalRepository repository;
    private final ServiceRegistryService registryService;

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listProposals() {
        return repository.findTop30ByOrderByCreatedAtDesc().stream().map(this::toView).toList();
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getProposal(Long id) {
        return toView(requireProposal(id));
    }

    @Transactional
    public Map<String, Object> createProposal(String yaml, String reason, String actor) {
        requireActor(actor);
        String cleanReason = requireReason(reason, "A change reason is required for the registry proposal");
        registryService.validateYaml(yaml);
        String contentHash = ServiceRegistryService.sha256(yaml);
        String baseHash = registryService.contentHash();
        if (Objects.equals(contentHash, baseHash)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Proposal content is identical to the current service registry");
        }
        if (repository.existsByStatusAndContentHash(STATUS_PENDING, contentHash)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "An identical pending registry proposal already exists");
        }
        ServiceRegistryProposal proposal = new ServiceRegistryProposal();
        proposal.setStatus(STATUS_PENDING);
        proposal.setYamlContent(yaml);
        proposal.setContentHash(contentHash);
        proposal.setBaseHash(baseHash);
        proposal.setReason(cleanReason);
        proposal.setCreatedBy(actor.trim());
        ServiceRegistryProposal saved = repository.save(proposal);
        log.info("Created service registry proposal {} by {}", saved.getId(), saved.getCreatedBy());
        return toView(saved);
    }

    @Transactional
    public Map<String, Object> createFromBackup(String backupFileName, String reason, String actor) {
        String yaml = registryService.readBackupContent(backupFileName);
        String cleanReason = requireReason(reason, "A reason is required to restore a registry backup");
        return createProposal(yaml, cleanReason + " (backup: " + backupFileName + ")", actor);
    }

    @Transactional
    public Map<String, Object> approve(Long id, String actor, String comment) {
        requireActor(actor);
        ServiceRegistryProposal proposal = requireProposal(id);
        requireStatus(proposal, STATUS_PENDING, "Only PENDING_APPROVAL proposals can be approved");
        if (proposal.getCreatedBy() != null && proposal.getCreatedBy().equalsIgnoreCase(actor.trim())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Separation of duties violation: proposal creator cannot approve their own registry change");
        }
        proposal.setStatus(STATUS_APPROVED);
        proposal.setReviewedBy(actor.trim());
        proposal.setReviewedAt(LocalDateTime.now());
        proposal.setReviewComment(comment);
        log.info("Approved service registry proposal {} by {}", id, actor);
        return toView(repository.save(proposal));
    }

    @Transactional
    public Map<String, Object> reject(Long id, String actor, String reason) {
        requireActor(actor);
        ServiceRegistryProposal proposal = requireProposal(id);
        requireStatus(proposal, STATUS_PENDING, "Only PENDING_APPROVAL proposals can be rejected");
        if (proposal.getCreatedBy() != null && proposal.getCreatedBy().equalsIgnoreCase(actor.trim())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Proposal creator must discard their own draft instead of rejecting it");
        }
        String cleanReason = requireReason(reason, "A rejection reason is required");
        proposal.setStatus(STATUS_REJECTED);
        proposal.setReviewedBy(actor.trim());
        proposal.setReviewedAt(LocalDateTime.now());
        proposal.setReviewComment(cleanReason);
        log.info("Rejected service registry proposal {} by {}", id, actor);
        return toView(repository.save(proposal));
    }

    @Transactional
    public Map<String, Object> publish(Long id, String actor) {
        requireActor(actor);
        ServiceRegistryProposal proposal = requireProposal(id);
        requireStatus(proposal, STATUS_APPROVED, "Only APPROVED proposals can be published");
        String currentHash = registryService.contentHash();
        if (!Objects.equals(currentHash, proposal.getBaseHash())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Service registry changed after this proposal was created; create a new proposal from the latest content");
        }
        String backupFile = registryService.saveRawYamlWithBackup(proposal.getYamlContent());
        proposal.setStatus(STATUS_PUBLISHED);
        proposal.setPublishedBy(actor.trim());
        proposal.setPublishedAt(LocalDateTime.now());
        proposal.setBackupFile(backupFile);
        log.info("Published service registry proposal {} by {} (backup {})", id, actor, backupFile);
        return toView(repository.save(proposal));
    }

    @Transactional
    public Map<String, Object> discard(Long id, String actor) {
        requireActor(actor);
        ServiceRegistryProposal proposal = requireProposal(id);
        if (STATUS_PUBLISHED.equals(proposal.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Published proposals cannot be discarded");
        }
        if (proposal.getCreatedBy() != null && !proposal.getCreatedBy().equalsIgnoreCase(actor.trim())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Only the proposal creator can discard this draft");
        }
        proposal.setStatus(STATUS_DISCARDED);
        proposal.setReviewedBy(actor.trim());
        proposal.setReviewedAt(LocalDateTime.now());
        proposal.setReviewComment("Discarded by creator");
        return toView(repository.save(proposal));
    }

    private ServiceRegistryProposal requireProposal(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Service registry proposal not found: " + id));
    }

    private void requireStatus(ServiceRegistryProposal proposal, String expected, String message) {
        if (!expected.equals(proposal.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    message + " (current status " + proposal.getStatus() + ")");
        }
    }

    private void requireActor(String actor) {
        if (actor == null || actor.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authenticated operator is required");
        }
    }

    private String requireReason(String reason, String message) {
        if (reason == null || reason.trim().length() < 3) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
        }
        return reason.trim();
    }

    private Map<String, Object> toView(ServiceRegistryProposal proposal) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", proposal.getId());
        view.put("status", proposal.getStatus());
        view.put("yaml", proposal.getYamlContent());
        view.put("contentHash", proposal.getContentHash());
        view.put("baseHash", proposal.getBaseHash());
        view.put("reason", proposal.getReason());
        view.put("createdBy", proposal.getCreatedBy());
        view.put("createdAt", proposal.getCreatedAt());
        view.put("reviewedBy", proposal.getReviewedBy());
        view.put("reviewedAt", proposal.getReviewedAt());
        view.put("reviewComment", proposal.getReviewComment());
        view.put("publishedBy", proposal.getPublishedBy());
        view.put("publishedAt", proposal.getPublishedAt());
        view.put("backupFile", proposal.getBackupFile());
        return view;
    }
}
