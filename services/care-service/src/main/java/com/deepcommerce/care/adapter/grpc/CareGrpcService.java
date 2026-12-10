package com.deepcommerce.care.adapter.grpc;

import com.deepcommerce.care.application.service.CareTicketService;
import com.deepcommerce.proto.care.CareServiceGrpc;
import com.deepcommerce.proto.care.EligibilityRequest;
import com.deepcommerce.proto.care.EligibilityResponse;
import com.deepcommerce.proto.care.RollbackExchangeRequest;
import com.deepcommerce.proto.care.RollbackExchangeResponse;
import com.deepcommerce.proto.care.RollbackReturnRequest;
import com.deepcommerce.proto.care.RollbackReturnResponse;
import io.grpc.stub.StreamObserver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.server.service.GrpcService;

import java.util.List;
import java.util.stream.Collectors;

@Slf4j
@GrpcService
@RequiredArgsConstructor
public class CareGrpcService extends CareServiceGrpc.CareServiceImplBase {

    private final CareTicketService careTicketService;

    @Override
    public void checkExchangeEligibility(EligibilityRequest request, StreamObserver<EligibilityResponse> responseObserver) {
        log.info("Checking exchange eligibility for orderId={}, lineIds={}", request.getOrderId(), request.getLineIdsList());
        try {
            List<String> lineIds = request.getLineIdsList();
            boolean eligible = careTicketService.checkExchangeEligibility(request.getOrderId(), lineIds);
            EligibilityResponse response = EligibilityResponse.newBuilder()
                    .setEligible(eligible)
                    .setExchangeTypeAllowed(eligible ? "SAME_SKU" : "NONE")
                    .build();
            responseObserver.onNext(response);
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to check exchange eligibility for order {}", request.getOrderId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void rollbackExchange(RollbackExchangeRequest request, StreamObserver<RollbackExchangeResponse> responseObserver) {
        log.info("Rolling back exchange for orderId={}, lineIds={}, reason={}",
                request.getOrderId(), request.getLineIdsList(), request.getReason());
        try {
            List<String> lineIds = request.getLineIdsList();
            careTicketService.rollbackExchange(request.getOrderId(), lineIds, request.getReason());
            RollbackExchangeResponse response = RollbackExchangeResponse.newBuilder()
                    .setSuccess(true)
                    .setMessage("Exchange rolled back successfully")
                    .build();
            responseObserver.onNext(response);
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to rollback exchange for order {}", request.getOrderId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void rollbackReturn(RollbackReturnRequest request, StreamObserver<RollbackReturnResponse> responseObserver) {
        log.info("Rolling back return for orderId={}, lineIds={}, reason={}",
                request.getOrderId(), request.getLineIdsList(), request.getReason());
        try {
            List<String> lineIds = request.getLineIdsList();
            careTicketService.rollbackReturn(request.getOrderId(), lineIds, request.getReason());
            RollbackReturnResponse response = RollbackReturnResponse.newBuilder()
                    .setSuccess(true)
                    .setMessage("Return rolled back successfully")
                    .build();
            responseObserver.onNext(response);
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to rollback return for order {}", request.getOrderId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }
}
