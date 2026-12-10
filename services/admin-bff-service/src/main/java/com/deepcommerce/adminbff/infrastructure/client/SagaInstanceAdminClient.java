package com.deepcommerce.adminbff.infrastructure.client;

import com.deepcommerce.proto.saga.*;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.client.inject.GrpcClient;
import org.springframework.stereotype.Component;

import java.util.List;

@Slf4j
@Component
public class SagaInstanceAdminClient {

    @GrpcClient("saga-orchestrator-service")
    private SagaInstanceAdminServiceGrpc.SagaInstanceAdminServiceBlockingStub sagaInstanceStub;

    public List<SagaInstance> listSagaInstances(int page, int size, String status) {
        try {
            ListSagaInstancesRequest.Builder builder = ListSagaInstancesRequest.newBuilder()
                    .setPage(page)
                    .setSize(size);
            if (status != null) builder.setStatus(status);
            return sagaInstanceStub.listSagaInstances(builder.build()).getInstancesList();
        } catch (Exception e) {
            log.warn("Failed to list saga instances: {}", e.getMessage());
            return List.of();
        }
    }

    public SagaInstance getSagaInstance(Long id) {
        try {
            GetSagaInstanceRequest req = GetSagaInstanceRequest.newBuilder().setId(id).build();
            return sagaInstanceStub.getSagaInstance(req);
        } catch (Exception e) {
            log.warn("Failed to get saga instance: {}", e.getMessage());
            return null;
        }
    }

    public List<SagaInstance> getSagaInstanceByOrderNo(String orderNo) {
        try {
            GetSagaInstanceByOrderNoRequest req = GetSagaInstanceByOrderNoRequest.newBuilder()
                    .setOrderNo(orderNo != null ? orderNo : "")
                    .build();
            return sagaInstanceStub.getSagaInstanceByOrderNo(req).getInstancesList();
        } catch (Exception e) {
            log.warn("Failed to get saga instance by order no: {}", e.getMessage());
            return List.of();
        }
    }

    public SagaDetail getSagaInstanceDetail(Long id) {
        try {
            GetSagaInstanceRequest req = GetSagaInstanceRequest.newBuilder().setId(id).build();
            return sagaInstanceStub.getSagaInstanceDetail(req);
        } catch (Exception e) {
            log.warn("Failed to get saga instance detail: {}", e.getMessage());
            return null;
        }
    }
}
