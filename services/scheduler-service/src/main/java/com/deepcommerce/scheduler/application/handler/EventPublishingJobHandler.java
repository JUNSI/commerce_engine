package com.deepcommerce.scheduler.application.handler;

import com.deepcommerce.platform.outbox.OutboxEvent;
import com.deepcommerce.platform.outbox.OutboxEventRepository;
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

    private final OutboxEventRepository outboxRepository;

    @Override
    public String jobType() {
        return "*"; // Fallback wildcard handler
    }

    @Override
    public Result handle(ScheduledJob job) throws Exception {
        OutboxEvent event = new OutboxEvent();
        event.setAggregateType("scheduler");
        event.setAggregateId(String.valueOf(job.getId()));
        event.setEventType("job.triggered.v1." + job.getJobType().toLowerCase());
        event.setPayload(job.getPayload() != null ? job.getPayload() : "{}");
        event.setDestination("scheduler.jobs");
        outboxRepository.save(event);
        log.info("Published scheduler job event: id={} type={}", job.getId(), job.getJobType());
        return Result.ok();
    }
}
