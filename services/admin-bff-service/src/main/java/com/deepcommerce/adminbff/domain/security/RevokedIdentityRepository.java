package com.deepcommerce.adminbff.domain.security;

import org.springframework.data.jpa.repository.JpaRepository;

public interface RevokedIdentityRepository extends JpaRepository<RevokedIdentity, Long> {
    boolean existsBySubject(String subject);
    boolean existsByUsername(String username);
    boolean existsByExternalId(String externalId);
}
