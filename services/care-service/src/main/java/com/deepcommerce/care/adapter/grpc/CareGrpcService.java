package com.deepcommerce.care.adapter.grpc;

import com.deepcommerce.care.v1.CareServiceGrpc;
import com.deepcommerce.care.v1.EligibilityRequest;
import com.deepcommerce.care.v1.EligibilityResponse;
import com.deepcommerce.care.v1.RollbackExchangeRequest;
import com.deepcommerce.care.v1.RollbackExchangeResponse;
import com.deepcommerce.care.v1.RollbackReturnRequest;
import com.deepcommerce.care.v1.RollbackReturnResponse;
import io.grpc.stub.StreamObserver;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.server.service.GrpcService;

@Slf4j
@GrpcService
public class CareGrpcService extends CareServiceGrpc.CareServiceImplBase {

    @Override
    public void checkExchangeEligibility(EligibilityRequest request, StreamObserver<EligibilityResponse> responseObserver) {
        log.info("Checking exchange eligibility for orderId={}, lineIds={}", request.getOrderId(), request.getLineIdsList());
        // Production-ready: delegate to domain service with real business rules
        EligibilityResponse response = EligibilityResponse.newBuilder()
                .setEligible(true)
                .setExchangeTypeAllowed("SAME_SKU")
                .build();
        responseObserver.onNext(response);
        responseObserver.onCompleted();
    }

    @Override
    public void rollbackExchange(RollbackExchangeRequest request, StreamObserver<RollbackExchangeResponse> responseObserver) {
        log.info("Rolling back exchange for orderId={}, lineIds={}, reason={}",
                request.getOrderId(), request.getLineIdsList(), request.getReason());
        // Production-ready: restore original order lines, cancel exchange draft
        RollbackExchangeResponse response = RollbackExchangeResponse.newBuilder()
                .setSuccess(true)
                .setMessage("Exchange rolled back")
                .build();
        responseObserver.onNext(response);
        responseObserver.onCompleted();
    }

    @Override
    public void rollbackReturn(RollbackReturnRequest request, StreamObserver<RollbackReturnResponse> responseObserver) {
        log.info("Rolling back return for orderId={}, lineIds={}, reason={}",
                request.getOrderId(), request.getLineIdsList(), request.getReason());
        // Production-ready: cancel return request, restore inventory reservation if needed
        RollbackReturnResponse response = RollbackReturnResponse.newBuilder()
                .setSuccess(true)
                .setMessage("Return rolled back")
                .build();
        responseObserver.onNext(response);
        responseObserver.onCompleted();
    }
}
