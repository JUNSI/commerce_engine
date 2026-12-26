package com.deepcommerce.admindomain.adapter.grpc;

import com.deepcommerce.admindomain.domain.audit.AuditLog;
import com.deepcommerce.admindomain.domain.audit.AuditLogRepository;
import com.deepcommerce.proto.audit.CreateAuditLogRequest;
import com.deepcommerce.proto.audit.GetAuditLogRequest;
import com.deepcommerce.proto.audit.ListAuditLogsRequest;
import com.deepcommerce.proto.audit.ListAuditLogsResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.grpc.stub.StreamObserver;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class AuditPrivacyTest {
    private static final String PRIVATE = "private-fixture";
    private final AuditLogRepository repository = mock(AuditLogRepository.class);
    private final AuditAdminGrpcService service = new AuditAdminGrpcService(repository);

    @Test
    void legacyMetadataNeverReachesEntityRenderingOrListAndDetailResponses() throws Exception {
        var row = new AuditLog();
        row.setId(42L);
        row.setAction("SYNC");
        row.setBeforeSnapshot(PRIVATE);
        row.setAfterSnapshot(PRIVATE);
        row.setIpAddress(PRIVATE);
        row.setRequestPath(PRIVATE);
        row.setUserAgent(PRIVATE);
        assertThat(row.toString()).isEqualTo("AuditLog(id=42)");
        assertThat(new ObjectMapper().writeValueAsString(row)).contains("SYNC").doesNotContain(PRIVATE);
        when(repository.findById(42L)).thenReturn(Optional.of(row));
        when(repository.findAll(any(Pageable.class))).thenReturn(new PageImpl<>(List.of(row)));
        var detail = new Reply<com.deepcommerce.proto.audit.AuditLog>();
        service.getAuditLog(GetAuditLogRequest.newBuilder().setId(42).build(), detail);
        var list = new Reply<ListAuditLogsResponse>();
        service.listAuditLogs(ListAuditLogsRequest.getDefaultInstance(), list);
        assertThat(list.value.getTotal()).isOne();
        assertThat(list.value.getLogs(0)).isEqualTo(detail.value);
        assertThat(detail.value.getAction()).isEqualTo("SYNC");
        assertThat(detail.value.toString()).doesNotContain(PRIVATE);
        assertThat(row.getBeforeSnapshot()).isEqualTo(PRIVATE);
    }

    @Test
    void createDoesNotEchoSnapshotsOrExposeRepositoryFailureDetails() {
        var request = CreateAuditLogRequest.newBuilder().setAction("SYNC").setAfterSnapshot(PRIVATE)
                .setRequestPath(PRIVATE).setUserAgent(PRIVATE).setIpAddress(PRIVATE).setBeforeSnapshot(PRIVATE).build();
        when(repository.save(any(AuditLog.class))).thenAnswer(call -> call.getArgument(0))
                .thenThrow(new IllegalStateException(PRIVATE));
        var saved = new Reply<com.deepcommerce.proto.audit.AuditLog>();
        service.createAuditLog(request, saved);
        assertThat(saved.value.toString()).contains("SYNC").doesNotContain(PRIVATE);
        var failed = new Reply<com.deepcommerce.proto.audit.AuditLog>();
        service.createAuditLog(request, failed);
        assertThat(failed.value).isNull();
        assertThat(failed.error.getMessage()).doesNotContain(PRIVATE);
    }

    private static final class Reply<T> implements StreamObserver<T> {
        T value;
        Throwable error;
        public void onNext(T item) { value = item; }
        public void onError(Throwable failure) { error = failure; }
        public void onCompleted() {}
    }
}
