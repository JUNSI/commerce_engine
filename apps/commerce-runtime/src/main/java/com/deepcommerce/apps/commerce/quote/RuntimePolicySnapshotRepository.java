package com.deepcommerce.apps.commerce.quote;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface RuntimePolicySnapshotRepository extends JpaRepository<RuntimePolicySnapshot, Long> {
    Optional<RuntimePolicySnapshot> findByReleaseNo(String releaseNo);
    Optional<RuntimePolicySnapshot> findFirstByScopeKeyOrderByVerifiedAtDesc(String scopeKey);
}
