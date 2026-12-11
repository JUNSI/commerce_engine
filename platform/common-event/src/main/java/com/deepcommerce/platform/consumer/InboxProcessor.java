package com.deepcommerce.platform.consumer;

import io.cloudevents.CloudEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.function.Consumer;

@Slf4j
@Component
@RequiredArgsConstructor
public class InboxProcessor {

    public enum Outcome { APPLIED, DUPLICATE, STALE, FAILED }

    @FunctionalInterface
    public interface Handler { void handle(CloudEvent event) throws Exception; }

    private final ConsumedEventRepository consumedEventRepository;

    @Transactional
    public Outcome consume(String handlerName, String eventType, CloudEvent event, Handler handler) {
        String eventId = event.getId();
        String tenantId = readExtension(event, "tenantid");
        String aggregateSource = readExtension(event, "aggregatetype");
        String aggregateId = readExtension(event, "aggregateid");
        Long aggregateVersion = readLongExtension(event, "aggregateversion");
        String fingerprint = sha256Fingerprint(event);

        // 1. Idempotency check
        var existing = consumedEventRepository.findByEventIdAndHandlerName(eventId, handlerName);
        if (existing.isPresent()) {
            log.debug("Inbox duplicate: eventId={}, handler={}", eventId, handlerName);
            recordOutcome(existing.get(), ConsumedEvent.InboxOutcome.DUPLICATE);
            return Outcome.DUPLICATE;
        }

        // 2. Create PENDING record
        ConsumedEvent record = new ConsumedEvent();
        record.setEventId(eventId);
        record.setTenantId(tenantId);
        record.setEventType(eventType);
        record.setHandlerName(handlerName);
        record.setEventFingerprint(fingerprint);
        record.setAggregateSource(aggregateSource);
        record.setAggregateId(aggregateId);
        record.setAggregateVersion(aggregateVersion);
        record.setOutcome(ConsumedEvent.InboxOutcome.PENDING);

        try {
            consumedEventRepository.save(record);
        } catch (DuplicateKeyException e) {
            log.debug("Inbox race condition detected: eventId={}, handler={}", eventId, handlerName);
            record.setOutcome(ConsumedEvent.InboxOutcome.DUPLICATE);
            return Outcome.DUPLICATE;
        }

        // 3. Version check
        if (aggregateVersion != null && aggregateSource != null && aggregateId != null) {
            Long latestVersion = consumedEventRepository
                    .findMaxAggregateVersion(aggregateSource, aggregateId, handlerName);
            if (latestVersion != null && aggregateVersion < latestVersion) {
                log.warn("Inbox stale event: eventId={}, version={} < latest={}",
                        eventId, aggregateVersion, latestVersion);
                record.setOutcome(ConsumedEvent.InboxOutcome.STALE);
                consumedEventRepository.save(record);
                return Outcome.STALE;
            }
        }

        // 4. Execute business handler
        try {
            handler.handle(event);
            record.setOutcome(ConsumedEvent.InboxOutcome.APPLIED);
            log.debug("Inbox applied: eventId={}, handler={}", eventId, handlerName);
        } catch (Exception e) {
            record.setOutcome(ConsumedEvent.InboxOutcome.FAILED);
            log.error("Inbox failed: eventId={}, handler={}", eventId, handlerName, e);
            throw new RuntimeException(e);
        }

        consumedEventRepository.save(record);
        return Outcome.APPLIED;
    }

    /** Legacy overload for backward compatibility. */
    @Transactional
    public void consume(String handlerName, String eventType, CloudEvent event, Consumer<CloudEvent> handler) {
        consume(handlerName, eventType, event, (Handler) handler::accept);
    }

    private String readExtension(CloudEvent event, String name) {
        Object val = event.getExtension(name);
        return val != null ? val.toString() : null;
    }

    private Long readLongExtension(CloudEvent event, String name) {
        Object val = event.getExtension(name);
        if (val == null) return null;
        try {
            return Long.parseLong(val.toString());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private String sha256Fingerprint(CloudEvent event) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            String raw = event.getType() + "|" + event.getSource() + "|" + event.getData();
            byte[] hash = digest.digest(raw.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : hash) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    private void recordOutcome(ConsumedEvent event, ConsumedEvent.InboxOutcome outcome) {
        event.setOutcome(outcome);
        consumedEventRepository.save(event);
    }
}
