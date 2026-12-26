package com.deepcommerce.apps.management.ciam;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface CustomerOtpChallengeRepository extends JpaRepository<CustomerOtpChallenge, Long> {
    Optional<CustomerOtpChallenge> findByChallengeId(String challengeId);
    List<CustomerOtpChallenge> findByTenantIdAndPhoneHashAndCreatedAtAfter(String tenantId, String phoneHash, LocalDateTime after);
    Optional<CustomerOtpChallenge> findFirstByTenantIdAndStepUpTokenAndStatusOrderByCreatedAtDesc(
        String tenantId, String stepUpToken, String status);
}
