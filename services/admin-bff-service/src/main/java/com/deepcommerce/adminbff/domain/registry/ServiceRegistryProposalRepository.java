package com.deepcommerce.adminbff.domain.registry;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ServiceRegistryProposalRepository extends JpaRepository<ServiceRegistryProposal, Long> {
    List<ServiceRegistryProposal> findTop30ByOrderByCreatedAtDesc();

    boolean existsByStatusAndContentHash(String status, String contentHash);
}
