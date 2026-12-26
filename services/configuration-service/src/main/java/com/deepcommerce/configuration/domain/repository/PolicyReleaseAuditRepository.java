package com.deepcommerce.configuration.domain.repository;

import com.deepcommerce.configuration.domain.entity.PolicyReleaseAudit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface PolicyReleaseAuditRepository extends JpaRepository<PolicyReleaseAudit, Long> {
    List<PolicyReleaseAudit> findByReleaseNoOrderByCreatedAtAsc(String releaseNo);

    List<PolicyReleaseAudit> findByReleaseNoOrderByCreatedAtDesc(String releaseNo);

    List<PolicyReleaseAudit> findByReleaseNo(String releaseNo);
}
