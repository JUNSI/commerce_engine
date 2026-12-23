package com.deepcommerce.apps.management.identity;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface StaffIdentityRepository extends JpaRepository<StaffIdentity, Long> {

    Optional<StaffIdentity> findByExternalId(String externalId);
}
