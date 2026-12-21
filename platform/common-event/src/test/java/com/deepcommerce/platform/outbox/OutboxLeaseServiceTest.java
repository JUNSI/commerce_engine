package com.deepcommerce.platform.outbox;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OutboxLeaseServiceTest {

    @Mock OutboxEventRepository repository;

    @Test
    void claimOnlyReturnsEventsWhoseConditionalUpdateSucceeds() {
        OutboxEvent first = new OutboxEvent();
        first.setId(1L);
        first.setEventType("order.created.v1");
        OutboxEvent second = new OutboxEvent();
        second.setId(2L);
        second.setEventType("order.created.v1");
        when(repository.findClaimable(any(Instant.class), any())).thenReturn(List.of(first, second));
        when(repository.claim(eq(1L), any(), any(Instant.class), any(Instant.class))).thenReturn(1);
        when(repository.claim(eq(2L), any(), any(Instant.class), any(Instant.class))).thenReturn(0);

        OutboxLeaseService service = new OutboxLeaseService(repository);
        List<OutboxLeaseService.Claim> claims = service.claim(Duration.ofSeconds(30));

        assertThat(claims).hasSize(1);
        assertThat(claims.get(0).event().getId()).isEqualTo(1L);
        assertThat(claims.get(0).token()).isNotBlank();
    }

    @Test
    void completeAndReleaseUseLeaseToken() {
        OutboxEvent event = new OutboxEvent();
        event.setId(7L);
        OutboxLeaseService.Claim claim = new OutboxLeaseService.Claim(event, "lease-7");
        when(repository.completeClaim(eq(7L), eq("lease-7"), any(Instant.class))).thenReturn(1);

        OutboxLeaseService service = new OutboxLeaseService(repository);
        assertThat(service.complete(claim)).isTrue();
        service.release(claim);

        verify(repository).completeClaim(eq(7L), eq("lease-7"), any(Instant.class));
        verify(repository).releaseClaim(7L, "lease-7");
    }
}
