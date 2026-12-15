package com.deepcommerce.admindomain.adapter.grpc;

import com.deepcommerce.admindomain.domain.approval.ApprovalHistoryRepository;
import com.deepcommerce.admindomain.domain.approval.ApprovalRepository;
import com.deepcommerce.proto.approval.*;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ApprovalWriteBoundaryTest {
    @Test
    void legacyRpcCannotCreateApprovedStateOrChooseAnApprover() {
        var records = mock(ApprovalRepository.class);
        var history = mock(ApprovalHistoryRepository.class);
        var adapter = new ApprovalAdminGrpcService(records, history);
        denied(out -> adapter.createApproval(CreateApprovalRequest.newBuilder()
                .setRequester("author").setTargetType("CONFIG_DRAFT").setStatus("APPROVED").build(), out));
        denied(out -> adapter.updateApprovalStatus(UpdateApprovalStatusRequest.newBuilder()
                .setId(1).setStatus("APPROVED").build(), out));
        denied(out -> adapter.approve(ApproveRequest.newBuilder().setId(1).setApprover("reviewer").build(), out));
        denied(out -> adapter.reject(RejectRequest.newBuilder().setId(1).setApprover("author").build(), out));
        verifyNoInteractions(records, history);
    }

    private static void denied(Consumer<StreamObserver<Approval>> call) {
        var failure = new AtomicReference<Throwable>();
        call.accept(new StreamObserver<>() {
            public void onNext(Approval result) { fail("Unexpected approval"); }
            public void onCompleted() { fail("Unexpected completion"); }
            public void onError(Throwable error) { assertTrue(failure.compareAndSet(null, error)); }
        });
        assertNotNull(failure.get());
        assertEquals(Status.Code.PERMISSION_DENIED, Status.fromThrowable(failure.get()).getCode());
    }
}
