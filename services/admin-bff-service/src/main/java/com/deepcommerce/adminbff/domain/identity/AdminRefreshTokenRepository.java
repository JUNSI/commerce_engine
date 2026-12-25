package com.deepcommerce.adminbff.domain.identity;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface AdminRefreshTokenRepository extends JpaRepository<AdminRefreshToken, Long> {
    Optional<AdminRefreshToken> findByTokenHash(String tokenHash);
    List<AdminRefreshToken> findBySubjectOrUsername(String subject, String username);
}
