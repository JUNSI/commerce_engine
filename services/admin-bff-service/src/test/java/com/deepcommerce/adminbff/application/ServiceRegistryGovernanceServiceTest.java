package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.domain.registry.ServiceRegistryProposal;
import com.deepcommerce.adminbff.domain.registry.ServiceRegistryProposalRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ServiceRegistryGovernanceServiceTest {

    private static final String BASE_YAML = """
            services:
              - {name: order, displayName: Order, category: core}
              - {name: bff, displayName: BFF, category: bff}
            dependencies:
              - {type: sync-query, caller: bff, callee: order, interface: GET /orders}
            """;

    private static final String UPDATED_YAML = """
            services:
              - {name: order, displayName: Order, category: core}
              - {name: bff, displayName: BFF, category: bff}
            dependencies:
              - {type: sync-query, caller: bff, callee: order, interface: GET /orders}
              - {type: sync-query, caller: bff, callee: bff, interface: GET /health}
            """;

    @TempDir
    Path tempDir;

    private ServiceRegistryService registry;
    private ServiceRegistryProposalRepository repository;
    private ServiceRegistryGovernanceService governance;
    private final Map<Long, ServiceRegistryProposal> store = new HashMap<>();
    private final AtomicLong ids = new AtomicLong(1);

    @BeforeEach
    void setUp() throws Exception {
        Path contracts = Files.createDirectories(tempDir.resolve("contracts"));
        Files.writeString(contracts.resolve("dependencies.yaml"), BASE_YAML);
        Files.writeString(tempDir.resolve("pom.xml"), "<project/>");
        registry = new ServiceRegistryService();
        ReflectionTestUtils.setField(registry, "registryPath", "contracts/dependencies.yaml");
        ReflectionTestUtils.setField(registry, "configuredRepoRoot", tempDir.toString());
        registry.init();

        repository = mock(ServiceRegistryProposalRepository.class);
        when(repository.save(any(ServiceRegistryProposal.class))).thenAnswer(invocation -> {
            ServiceRegistryProposal proposal = invocation.getArgument(0);
            if (proposal.getId() == null) proposal.setId(ids.getAndIncrement());
            store.put(proposal.getId(), proposal);
            return proposal;
        });
        when(repository.findById(anyLong())).thenAnswer(invocation -> Optional.ofNullable(store.get(invocation.getArgument(0))));
        when(repository.existsByStatusAndContentHash(anyString(), anyString())).thenAnswer(invocation -> store.values().stream()
                .anyMatch(p -> invocation.getArgument(0).equals(p.getStatus())
                        && invocation.getArgument(1).equals(p.getContentHash())));
        governance = new ServiceRegistryGovernanceService(repository, registry);
    }

    @Test
    void proposalRequiresIndependentApprovalAndPublishesWithBackup() {
        Map<String, Object> created = governance.createProposal(UPDATED_YAML, "Add health dependency", "creator");
        long id = ((Number) created.get("id")).longValue();
        assertEquals(ServiceRegistryGovernanceService.STATUS_PENDING, created.get("status"));

        ResponseStatusException selfApprove = assertThrows(ResponseStatusException.class,
                () -> governance.approve(id, "creator", "self"));
        assertEquals(403, selfApprove.getStatusCode().value());
        assertTrue(selfApprove.getReason().contains("Separation of duties"));

        ResponseStatusException earlyPublish = assertThrows(ResponseStatusException.class,
                () -> governance.publish(id, "creator"));
        assertEquals(409, earlyPublish.getStatusCode().value());

        governance.approve(id, "approver", "looks good");
        Map<String, Object> published = governance.publish(id, "publisher");
        assertEquals(ServiceRegistryGovernanceService.STATUS_PUBLISHED, published.get("status"));
        assertNotNull(published.get("backupFile"));
        assertEquals(UPDATED_YAML, registry.getRawYaml());
    }

    @Test
    void staleProposalIsRejectedAfterRegistryChanged() {
        Map<String, Object> first = governance.createProposal(UPDATED_YAML, "First change", "creator");
        long firstId = ((Number) first.get("id")).longValue();
        governance.approve(firstId, "approver", "ok");
        governance.publish(firstId, "publisher");

        Map<String, Object> stale = governance.createProposal(REG_YAML_WITH_EXTRA_COMMENT, "Second change", "creator");
        long staleId = ((Number) stale.get("id")).longValue();
        governance.approve(staleId, "approver", "ok");
        // Registry changes independently after proposal creation.
        registry.saveRawYaml(BASE_YAML);
        ResponseStatusException conflict = assertThrows(ResponseStatusException.class,
                () -> governance.publish(staleId, "publisher"));
        assertEquals(409, conflict.getStatusCode().value());
        assertTrue(conflict.getReason().contains("changed after this proposal was created"));
    }

    private static final String REG_YAML_WITH_EXTRA_COMMENT = BASE_YAML + "\n# extra\n";

    @Test
    void validationRejectsIdenticalContentAndRejectRequiresReason() {
        ResponseStatusException same = assertThrows(ResponseStatusException.class,
                () -> governance.createProposal(BASE_YAML, "No-op", "creator"));
        assertEquals(400, same.getStatusCode().value());

        Map<String, Object> created = governance.createProposal(UPDATED_YAML, "Change", "creator");
        long id = ((Number) created.get("id")).longValue();
        ResponseStatusException selfReject = assertThrows(ResponseStatusException.class,
                () -> governance.reject(id, "creator", "withdraw"));
        assertEquals(403, selfReject.getStatusCode().value());
        ResponseStatusException noReason = assertThrows(ResponseStatusException.class,
                () -> governance.reject(id, "reviewer", "  "));
        assertEquals(400, noReason.getStatusCode().value());
        governance.reject(id, "reviewer", "Not needed");
        assertEquals(ServiceRegistryGovernanceService.STATUS_REJECTED,
                governance.getProposal(id).get("status"));
    }
}
