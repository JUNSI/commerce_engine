package com.deepcommerce.adminbff.domain.pdp;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface PdpDelegationRepository extends JpaRepository<PdpDelegation, Long> {
    Optional<PdpDelegation> findByDelegationNo(String delegationNo);
    List<PdpDelegation> findByTenantIdOrderByCreatedAtDesc(String tenantId);
    List<PdpDelegation> findByTenantIdAndDelegateeAndStatus(String tenantId, String delegatee, String status);
}
