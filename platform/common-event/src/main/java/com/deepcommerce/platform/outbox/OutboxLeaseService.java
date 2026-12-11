package com.deepcommerce.platform.outbox;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
public class OutboxLeaseService {

    private final OutboxEventRepository repository;

    public record Claim(OutboxEvent event, String token) {}

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public List<Claim> claim(Duration lease) {
        List<OutboxEvent> events = repository.lockNextClaimable();
        long leaseUntilMicros = Instant.now().plus(lease).getEpochSecond() * 1_000_000L;
        return events.stream()
            .map(e -> {
                String token = UUID.randomUUID().toString();
                int updated = repository.claim(e.getId(), token, leaseUntilMicros);
                if (updated > 0) {
                    return new Claim(e, token);
                }
                return null;
            })
            .filter(c -> c != null)
            .toList();
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void complete(Claim claim) {
        repository.completeClaim(claim.event().getId(), claim.token());
    }
}
