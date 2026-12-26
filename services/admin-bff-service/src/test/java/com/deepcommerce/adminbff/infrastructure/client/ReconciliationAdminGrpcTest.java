package com.deepcommerce.adminbff.infrastructure.client;

import com.deepcommerce.proto.recon.*;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

class ReconciliationAdminGrpcTest extends AdminGrpcContract<ReconciliationAdminClient> {
    ReconciliationAdminGrpcTest() {
        super(new ReconciliationAdminClient(), ReconciliationAdminServiceGrpc::newBlockingStub);
    }

    @Test
    void listReconciliationRecords() throws IOException {
        var request = ListReconciliationRecordsRequest.newBuilder().setPage(3).setSize(17)
                .setStatus("OPEN").build();
        var first = ReconciliationRecord.newBuilder().setId(431L).build();
        var second = ReconciliationRecord.newBuilder().setId(207L).build();
        var reply = ListReconciliationRecordsResponse.newBuilder()
                .addRecords(first).addRecords(second).build();
        check(ReconciliationAdminServiceGrpc.getListReconciliationRecordsMethod(), request, reply,
                () -> client.listReconciliationRecords(3, 17, "OPEN"),
                List.of(first, second), List.of());
    }

    @Test
    void getReconciliationRecord() throws IOException {
        var request = GetReconciliationRecordRequest.newBuilder().setId(431L).build();
        var reply = ReconciliationRecord.newBuilder().setId(431L).build();
        check(ReconciliationAdminServiceGrpc.getGetReconciliationRecordMethod(), request, reply,
                () -> client.getReconciliationRecord(431L),
                reply, null);
    }

    @Test
    void createReconciliationRecord() throws IOException {
        var request = CreateReconciliationRecordRequest.newBuilder()
                .setReconciliationNo("reconciliation-no-31").setChannel("channel-31")
                .setAdapterVendor("adapter-vendor-31").setOrderNo("ORD-431").build();
        var reply = ReconciliationRecord.newBuilder().setId(431L).build();
        check(ReconciliationAdminServiceGrpc.getCreateReconciliationRecordMethod(), request, reply,
                () -> client.createReconciliationRecord(request),
                reply, null);
    }

    @Test
    void updateReconciliationRecord() throws IOException {
        var request = UpdateReconciliationRecordRequest.newBuilder().setId(431L)
                .setPlatformAmount("101.30").setChannelAmount("100.10").setDiffAmount("1.20").build();
        var reply = ReconciliationRecord.newBuilder().setId(431L).build();
        check(ReconciliationAdminServiceGrpc.getUpdateReconciliationRecordMethod(), request, reply,
                () -> client.updateReconciliationRecord(request),
                reply, null);
    }

    @Test
    void confirmReconciliationRecord() throws IOException {
        var request = ConfirmReconciliationRecordRequest.newBuilder().setId(431L)
                .setConfirmedBy("confirmed-by-31").build();
        var reply = ReconciliationRecord.newBuilder().setId(431L).build();
        check(ReconciliationAdminServiceGrpc.getConfirmReconciliationRecordMethod(), request, reply,
                () -> client.confirmReconciliationRecord(431L, "confirmed-by-31"),
                reply, null);
    }

    @Test
    void adjustReconciliationRecord() throws IOException {
        var request = AdjustReconciliationRecordRequest.newBuilder().setId(431L)
                .setAdjustedBy("adjusted-by-31").setRemark("remark-31").build();
        var reply = ReconciliationRecord.newBuilder().setId(431L).build();
        check(ReconciliationAdminServiceGrpc.getAdjustReconciliationRecordMethod(), request, reply,
                () -> client.adjustReconciliationRecord(431L, "adjusted-by-31", "remark-31"),
                reply, null);
    }

    @Test
    void closeReconciliationRecord() throws IOException {
        var request = CloseReconciliationRecordRequest.newBuilder().setId(431L)
                .setClosedBy("closed-by-31").setRemark("remark-31").build();
        var reply = ReconciliationRecord.newBuilder().setId(431L).build();
        check(ReconciliationAdminServiceGrpc.getCloseReconciliationRecordMethod(), request, reply,
                () -> client.closeReconciliationRecord(431L, "closed-by-31", "remark-31"),
                reply, null);
    }
}
