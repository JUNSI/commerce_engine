package com.deepcommerce.platform.outbox;

import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

@org.springframework.stereotype.Component
public class OutboxLeaseService {
    public record Claim(OutboxEvent event, String token) {}
    private final OutboxEventRepository repository;
    private final TransactionTemplate transaction;

    public OutboxLeaseService(OutboxEventRepository repository, PlatformTransactionManager manager) {
        this.repository = repository;
        transaction = new TransactionTemplate(manager);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public Optional<Claim> claim(Duration lease) {
        if (lease.isNegative() || lease.toMillis() == 0) throw new IllegalArgumentException("lease must be positive");
        return transaction.execute(status -> {
            var rows = repository.lockNextClaimable();
            if (rows.isEmpty()) return Optional.empty();
            var token = UUID.randomUUID().toString();
            var event = rows.get(0);
            if (repository.claim(event.getId(), token, Math.multiplyExact(lease.toMillis(), 1000)) != 1) {
                throw new IllegalStateException("Locked Outbox row could not be claimed");
            }
            return Optional.of(new Claim(event, token));
        });
    }

    public boolean complete(Claim claim) {
        return Boolean.TRUE.equals(transaction.execute(status ->
                repository.completeClaim(claim.event().getId(), claim.token()) == 1));
    }
}
