package com.deepcommerce.scheduler.application.handler;

import com.deepcommerce.platform.outbox.OutboxWriter;
import com.deepcommerce.scheduler.domain.entity.ScheduledJob;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Default handler that publishes the job payload as an outbox event.
 * Target services consume the event and perform the actual business action.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EventPublishingJobHandler implements JobHandler {

    private final OutboxWriter outboxRepository;

    @Override
    public String jobType() {
        return "*"; // Fallback wildcard handler
    }

    @Override
    @org.springframework.transaction.annotation.Transactional(
            propagation = org.springframework.transaction.annotation.Propagation.MANDATORY, rollbackFor = Exception.class)
    public Result handle(ScheduledJob job) throws Exception {
        outboxRepository.enqueue("scheduler", String.valueOf(job.getId()), "job.triggered.v1." + job.getJobType().toLowerCase(), job.getPayload() != null ? job.getPayload() : "{}", "scheduler.jobs");
        log.info("Published scheduler job event: id={} type={}", job.getId(), job.getJobType());
        return Result.ok();
    }
}
