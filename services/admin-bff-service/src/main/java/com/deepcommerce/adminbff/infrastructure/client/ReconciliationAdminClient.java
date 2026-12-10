package com.deepcommerce.adminbff.infrastructure.client;

import com.deepcommerce.proto.recon.*;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.client.inject.GrpcClient;
import org.springframework.stereotype.Component;

import java.util.List;

@Slf4j
@Component
public class ReconciliationAdminClient {

    @GrpcClient("admin-domain-service")
    private ReconciliationAdminServiceGrpc.ReconciliationAdminServiceBlockingStub reconciliationStub;

    public List<ReconciliationRecord> listReconciliationRecords(int page, int size, String status) {
        try {
            ListReconciliationRecordsRequest.Builder builder = ListReconciliationRecordsRequest.newBuilder()
                    .setPage(page)
                    .setSize(size);
            if (status != null) builder.setStatus(status);
            return reconciliationStub.listReconciliationRecords(builder.build()).getRecordsList();
        } catch (Exception e) {
            log.warn("Failed to list reconciliation records: {}", e.getMessage());
            return List.of();
        }
    }

    public ReconciliationRecord getReconciliationRecord(Long id) {
        try {
            GetReconciliationRecordRequest req = GetReconciliationRecordRequest.newBuilder().setId(id).build();
            return reconciliationStub.getReconciliationRecord(req);
        } catch (Exception e) {
            log.warn("Failed to get reconciliation record: {}", e.getMessage());
            return null;
        }
    }

    public ReconciliationRecord createReconciliationRecord(CreateReconciliationRecordRequest req) {
        try {
            return reconciliationStub.createReconciliationRecord(req);
        } catch (Exception e) {
            log.warn("Failed to create reconciliation record: {}", e.getMessage());
            return null;
        }
    }

    public ReconciliationRecord updateReconciliationRecord(UpdateReconciliationRecordRequest req) {
        try {
            return reconciliationStub.updateReconciliationRecord(req);
        } catch (Exception e) {
            log.warn("Failed to update reconciliation record: {}", e.getMessage());
            return null;
        }
    }

    public ReconciliationRecord confirmReconciliationRecord(Long id, String confirmedBy) {
        try {
            ConfirmReconciliationRecordRequest req = ConfirmReconciliationRecordRequest.newBuilder()
                    .setId(id)
                    .setConfirmedBy(confirmedBy != null ? confirmedBy : "")
                    .build();
            return reconciliationStub.confirmReconciliationRecord(req);
        } catch (Exception e) {
            log.warn("Failed to confirm reconciliation record: {}", e.getMessage());
            return null;
        }
    }

    public ReconciliationRecord adjustReconciliationRecord(Long id, String adjustedBy, String remark) {
        try {
            AdjustReconciliationRecordRequest req = AdjustReconciliationRecordRequest.newBuilder()
                    .setId(id)
                    .setAdjustedBy(adjustedBy != null ? adjustedBy : "")
                    .setRemark(remark != null ? remark : "")
                    .build();
            return reconciliationStub.adjustReconciliationRecord(req);
        } catch (Exception e) {
            log.warn("Failed to adjust reconciliation record: {}", e.getMessage());
            return null;
        }
    }

    public ReconciliationRecord closeReconciliationRecord(Long id, String closedBy, String remark) {
        try {
            CloseReconciliationRecordRequest req = CloseReconciliationRecordRequest.newBuilder()
                    .setId(id)
                    .setClosedBy(closedBy != null ? closedBy : "")
                    .setRemark(remark != null ? remark : "")
                    .build();
            return reconciliationStub.closeReconciliationRecord(req);
        } catch (Exception e) {
            log.warn("Failed to close reconciliation record: {}", e.getMessage());
            return null;
        }
    }
}
