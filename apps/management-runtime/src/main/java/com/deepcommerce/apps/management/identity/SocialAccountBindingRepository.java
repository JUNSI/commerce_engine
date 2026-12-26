package com.deepcommerce.apps.management.identity;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface SocialAccountBindingRepository extends JpaRepository<SocialAccountBinding, Long> {
    Optional<SocialAccountBinding> findByTenantIdAndProviderAndProviderSubject(
        String tenantId, String provider, String providerSubject);

    List<SocialAccountBinding> findByTenantIdAndCustomerIdOrderByUpdatedAtDesc(
        String tenantId, String customerId);

    Optional<SocialAccountBinding> findFirstByTenantIdAndCustomerIdAndProviderAndStatus(
        String tenantId, String customerId, String provider, String status);
}
