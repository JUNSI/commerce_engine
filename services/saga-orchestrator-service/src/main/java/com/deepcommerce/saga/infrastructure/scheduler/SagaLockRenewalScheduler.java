package com.deepcommerce.saga.infrastructure.scheduler;

import com.deepcommerce.saga.domain.SagaInstance;
import com.deepcommerce.saga.domain.SagaStatus;
import com.deepcommerce.saga.domain.repository.SagaInstanceRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Heartbeat scheduler that periodically renews saga locks held by this worker.
 * Also recovers stale locks (expired but still marked IN_PROGRESS) so other workers can pick them up.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SagaLockRenewalScheduler {

    private final SagaInstanceRepository sagaInstanceRepository;

    @Value("${saga.worker.id:${spring.application.name:worker}-0}")
    private String workerId;

    @Value("${saga.lock.ttl-minutes:5}")
    private int lockTtlMinutes;

    @Value("${saga.lock.renew-interval-ms:60000}")
    private long renewIntervalMs;

    @Transactional
    @Scheduled(fixedDelayString = "${saga.lock.renew-interval-ms:60000}")
    public void renewLocks() {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime newExpiresAt = now.plusMinutes(lockTtlMinutes);
        String status = SagaStatus.IN_PROGRESS.name();

        List<SagaInstance> locked = sagaInstanceRepository.findLockedBy(workerId, status);
        if (locked.isEmpty()) {
            return;
        }
        int renewed = 0;
        for (SagaInstance instance : locked) {
            int rows = sagaInstanceRepository.renewLock(instance.getId(), workerId, newExpiresAt, status);
            if (rows > 0) {
                renewed++;
            }
        }
        log.debug("Renewed {} saga locks for worker {}", renewed, workerId);
    }

    @Transactional
    @Scheduled(fixedDelayString = "${saga.lock.recovery-interval-ms:120000}")
    public void recoverStaleLocks() {
        LocalDateTime now = LocalDateTime.now();
        String status = SagaStatus.IN_PROGRESS.name();
        List<SagaInstance> stale = sagaInstanceRepository.findStaleLocks(status, now);
        if (stale.isEmpty()) {
            return;
        }
        for (SagaInstance instance : stale) {
            log.warn("Recovering stale saga lock: id={} sagaKey={} oldWorker={}",
                    instance.getId(), instance.getSagaKey(), instance.getLockedBy());
            // Release the stale lock so another worker can pick it up
            sagaInstanceRepository.unlock(instance.getId(), instance.getLockedBy());
        }
        log.info("Recovered {} stale saga locks", stale.size());
    }
}
