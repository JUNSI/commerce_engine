package com.deepcommerce.payment.adapter.grpc;

import com.deepcommerce.payment.application.service.PaymentService;
import com.deepcommerce.payment.domain.entity.Payment;
import com.deepcommerce.payment.domain.repository.PaymentRepository;
import com.deepcommerce.proto.payment.*;
import io.grpc.stub.StreamObserver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.server.service.GrpcService;

import java.math.BigDecimal;
import java.util.List;

@Slf4j
@GrpcService
@RequiredArgsConstructor
public class PaymentGrpcService extends PaymentServiceGrpc.PaymentServiceImplBase {

    private final PaymentService paymentService;
    private final PaymentRepository paymentRepository;

    @Override
    public void create(CreateRequest request,
                       StreamObserver<PaymentResponse> responseObserver) {
        try {
            Payment payment = paymentService.createPayment(
                    request.getOrderId(),
                    new BigDecimal(request.getAmount()),
                    request.getCurrency(),
                    request.getMethod()
            );
            responseObserver.onNext(toResponse(payment));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to create payment for order {}", request.getOrderId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void preauthorize(PreauthorizeRequest request,
                             StreamObserver<PaymentResponse> responseObserver) {
        try {
            Payment payment = paymentService.preauthorize(
                    request.getOrderId(),
                    new BigDecimal(request.getAmount()),
                    request.getCurrency(),
                    request.getMethod()
            );
            responseObserver.onNext(toResponse(payment));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to preauthorize payment for order {}", request.getOrderId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void cancelPreauth(CancelPreauthRequest request,
                              StreamObserver<PaymentResponse> responseObserver) {
        try {
            Payment payment = paymentService.cancelPreauth(request.getPaymentId());
            responseObserver.onNext(toResponse(payment));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to cancel preauth {}", request.getPaymentId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void confirm(ConfirmRequest request,
                        StreamObserver<PaymentResponse> responseObserver) {
        try {
            Payment payment = paymentRepository.findByPaymentNo(request.getPaymentId())
                    .orElseThrow(() -> new RuntimeException("Payment not found: " + request.getPaymentId()));
            Payment saved = paymentService.markPaid(payment.getId(), "gRPC-confirm");
            responseObserver.onNext(toResponse(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to confirm payment {}", request.getPaymentId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void close(CloseRequest request,
                      StreamObserver<PaymentResponse> responseObserver) {
        try {
            Payment payment = paymentRepository.findByPaymentNo(request.getPaymentId())
                    .orElseThrow(() -> new RuntimeException("Payment not found: " + request.getPaymentId()));
            Payment saved = paymentService.closePayment(payment.getId());
            responseObserver.onNext(toResponse(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to close payment {}", request.getPaymentId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void refund(RefundRequest request,
                       StreamObserver<PaymentResponse> responseObserver) {
        try {
            Payment payment = paymentRepository.findByPaymentNo(request.getPaymentId())
                    .orElseThrow(() -> new RuntimeException("Payment not found: " + request.getPaymentId()));
            paymentService.refund(payment.getId(), new BigDecimal(request.getAmount()), request.getReason());
            Payment updated = paymentRepository.findByPaymentNo(request.getPaymentId())
                    .orElseThrow(() -> new RuntimeException("Payment not found after refund: " + request.getPaymentId()));
            responseObserver.onNext(toResponse(updated));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to refund payment {}", request.getPaymentId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void getDetails(GetDetailsRequest request,
                           StreamObserver<PaymentResponse> responseObserver) {
        try {
            Payment payment = paymentRepository.findByPaymentNo(request.getPaymentId())
                    .orElseThrow(() -> new RuntimeException("Payment not found: " + request.getPaymentId()));
            responseObserver.onNext(toResponse(payment));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to get payment details {}", request.getPaymentId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void listByOrder(ListByOrderRequest request,
                            StreamObserver<ListPaymentsResponse> responseObserver) {
        try {
            List<Payment> payments = paymentService.findByOrderNo(request.getOrderId());
            ListPaymentsResponse.Builder builder = ListPaymentsResponse.newBuilder();
            for (Payment payment : payments) {
                builder.addPayments(toResponse(payment));
            }
            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to list payments for order {}", request.getOrderId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    private PaymentResponse toResponse(Payment payment) {
        PaymentResponse.Builder builder = PaymentResponse.newBuilder()
                .setPaymentId(payment.getPaymentNo())
                .setOrderId(payment.getOrderNo() != null ? payment.getOrderNo() : "")
                .setStatus(payment.getStatus())
                .setAmount(payment.getAmount() != null ? payment.getAmount().toPlainString() : "")
                .setCurrency(payment.getCurrency() != null ? payment.getCurrency() : "")
                .setMethod(payment.getPaymentMethod() != null ? payment.getPaymentMethod() : "")
                .setProvider(payment.getChannel() != null ? payment.getChannel() : "");
        if (payment.getCreatedAt() != null) {
            builder.setCreatedAt(payment.getCreatedAt().toString());
        }
        if (payment.getPaidAt() != null) {
            builder.setPaidAt(payment.getPaidAt().toString());
        }
        return builder.build();
    }
}
