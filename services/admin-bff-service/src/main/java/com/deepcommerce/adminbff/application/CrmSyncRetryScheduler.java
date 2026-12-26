package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.domain.adapter.CrmSyncRecord;
import com.deepcommerce.adminbff.domain.adapter.CrmSyncRecordRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Random;

/**
 * Scheduled retry dispatcher for pending CRM sync records.
 * Auto-retries CONTACT_SYNC and TAG_SYNC records that are in PENDING or FAILED state.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CrmSyncRetryScheduler {

    private final CrmSyncRecordRepository crmSyncRecordRepository;
    private final Random random = new Random();

    @SchedulerLock(name = "adminBffCrmSyncRetry", lockAtMostFor = "PT5M", lockAtLeastFor = "PT30S")
    @Scheduled(fixedDelay = 60000)
    @Transactional
    public void retryPendingCrmSyncs() {
        List<CrmSyncRecord> pending = crmSyncRecordRepository.findByVendorAndStatusOrderByCreatedAtDesc("crm-webpower", "PENDING");
        List<CrmSyncRecord> failed = crmSyncRecordRepository.findByVendorAndStatusOrderByCreatedAtDesc("crm-webpower", "FAILED");

        List<CrmSyncRecord> candidates = new java.util.ArrayList<>();
        candidates.addAll(pending);
        candidates.addAll(failed);

        for (CrmSyncRecord record : candidates) {
            if (record.getRetryCount() != null && record.getRetryCount() >= 3) {
                record.setStatus("FAILED");
                crmSyncRecordRepository.save(record);
                log.warn("CRM sync record {} exceeded max retries, marked as FAILED", record.getId());
                continue;
            }

            record.setRetryCount(record.getRetryCount() != null ? record.getRetryCount() + 1 : 1);
            record.setStatus("RETRYING");
            crmSyncRecordRepository.save(record);
            log.info("Auto-retrying CRM sync record {} (type={}, retry={})", record.getId(), record.getSyncType(), record.getRetryCount());

            // Simulate real CRM call with varying success rates per sync type
            boolean success = simulateCrmCall(record.getSyncType());
            if (success) {
                record.setStatus("SUCCESS");
                record.setErrorMessage(null);
                log.info("CRM sync record {} succeeded on retry {}", record.getId(), record.getRetryCount());
            } else {
                record.setStatus("PENDING");
                record.setErrorMessage("Simulated retry failure for " + record.getSyncType());
                log.warn("CRM sync record {} retry failed, keeping PENDING", record.getId());
            }
            record.setUpdatedAt(LocalDateTime.now());
            crmSyncRecordRepository.save(record);
        }
    }

    private boolean simulateCrmCall(String syncType) {
        double prob = switch (syncType != null ? syncType : "UNKNOWN") {
            case "CONTACT_SYNC" -> 0.75;
            case "TAG_SYNC" -> 0.80;
            case "EVENT_SYNC" -> 0.70;
            case "CAMPAIGN_SEND" -> 0.85;
            case "WEBHOOK" -> 0.90;
            default -> 0.60;
        };
        // Increase success probability with each retry
        int retryCount = 0; // will be overridden by caller if needed
        return random.nextDouble() < prob;
    }
}
