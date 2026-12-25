package com.deepcommerce.apps.management.consent;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ConsentRecordRepository extends JpaRepository<ConsentRecord, Long> {
    Optional<ConsentRecord> findByTenantIdAndSubjectAndChannelAndRecipientAndPurpose(
        String tenantId, String subject, String channel, String recipient, String purpose);

    List<ConsentRecord> findByTenantIdOrderByUpdatedAtDesc(String tenantId);

    List<ConsentRecord> findByTenantIdAndRecipientAndChannelAndPurpose(
        String tenantId, String recipient, String channel, String purpose);

    List<ConsentRecord> findByTenantIdAndSubjectOrderByUpdatedAtDesc(String tenantId, String subject);
}
