package com.deepcommerce.platform.outbox;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Portable outbox claim/complete/release lease manager. Uses conditional JPQL updates
 * so it works on both MySQL and H2 without MySQL-only SKIP LOCKED syntax. Multiple
 * relays may scan the same candidates; only one claim update succeeds per event.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OutboxLeaseService {

    private final OutboxEventRepository repository;

    public record Claim(OutboxEvent event, String token) {}

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public List<Claim> claim(Duration lease) {
        Instant now = Instant.now();
        Instant until = now.plus(lease);
        List<OutboxEvent> candidates = repository.findClaimable(now, PageRequest.of(0, 100));
        if (candidates.isEmpty()) {
            return List.of();
        }
        List<Claim> claimed = new ArrayList<>();
        for (OutboxEvent event : candidates) {
            String token = UUID.randomUUID().toString();
            int updated = repository.claim(event.getId(), token, now, until);
            if (updated > 0) {
                claimed.add(new Claim(event, token));
            }
        }
        return claimed;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean complete(Claim claim) {
        return repository.completeClaim(claim.event().getId(), claim.token(), Instant.now()) > 0;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void release(Claim claim) {
        if (claim != null && claim.token() != null) {
            repository.releaseClaim(claim.event().getId(), claim.token());
        }
    }
}
