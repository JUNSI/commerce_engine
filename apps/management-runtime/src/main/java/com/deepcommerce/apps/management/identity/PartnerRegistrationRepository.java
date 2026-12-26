package com.deepcommerce.apps.management.identity;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface PartnerRegistrationRepository extends JpaRepository<PartnerRegistration, Long> {
    Optional<PartnerRegistration> findByPartnerId(String partnerId);
    List<PartnerRegistration> findByTenantIdOrderByCreatedAtDesc(String tenantId);
}
