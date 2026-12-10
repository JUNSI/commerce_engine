package com.deepcommerce.payment.adapter.grpc;

import com.deepcommerce.payment.application.service.PaymentService;
import com.deepcommerce.payment.domain.entity.Payment;
import com.deepcommerce.payment.domain.entity.PaymentTransaction;
import com.deepcommerce.payment.domain.repository.PaymentRepository;
import com.deepcommerce.payment.domain.repository.PaymentTransactionRepository;
import com.deepcommerce.proto.payment.*;
import io.grpc.stub.StreamObserver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.server.service.GrpcService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.util.List;

@Slf4j
@GrpcService
@RequiredArgsConstructor
public class PaymentAdminGrpcService extends PaymentAdminServiceGrpc.PaymentAdminServiceImplBase {

    private final PaymentRepository paymentRepository;
    private final PaymentTransactionRepository paymentTransactionRepository;
    private final PaymentService paymentService;

    @Override
    public void listPayments(ListPaymentsRequest request,
                             StreamObserver<ListAdminPaymentsResponse> responseObserver) {
        try {
            Pageable pageable = PageRequest.of(
                    Math.max(request.getPage(), 0),
                    request.getSize() > 0 ? request.getSize() : 20);
            Page<Payment> page;

            if (request.getOrderNo() != null && !request.getOrderNo().isEmpty()) {
                List<Payment> list = paymentRepository.findByOrderNo(request.getOrderNo());
                page = new org.springframework.data.domain.PageImpl<>(list, pageable, list.size());
            } else if (request.getStatus() != null && !request.getStatus().isEmpty()) {
                page = paymentRepository.findByStatus(request.getStatus(), pageable);
            } else {
                page = paymentRepository.findAll(pageable);
            }

            ListAdminPaymentsResponse.Builder builder = ListAdminPaymentsResponse.newBuilder();
            for (Payment payment : page.getContent()) {
                builder.addPayments(toPaymentMessage(payment));
            }
            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to list payments", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void getPayment(GetPaymentRequest request,
                           StreamObserver<com.deepcommerce.proto.payment.Payment> responseObserver) {
        try {
            Payment payment = paymentRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("Payment not found: " + request.getId()));
            responseObserver.onNext(toPaymentMessage(payment));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to get payment {}", request.getId(), e);
            responseObserver.onError(io.grpc.Status.NOT_FOUND.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void getPaymentDetail(GetPaymentRequest request,
                                 StreamObserver<PaymentDetail> responseObserver) {
        try {
            Payment payment = paymentRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("Payment not found: " + request.getId()));
            List<PaymentTransaction> transactions = paymentTransactionRepository.findByPaymentIdOrderByCreatedAtDesc(payment.getId());

            PaymentDetail.Builder builder = PaymentDetail.newBuilder()
                    .setId(payment.getId() != null ? payment.getId() : 0L)
                    .setPaymentNo(payment.getPaymentNo() != null ? payment.getPaymentNo() : "")
                    .setOrderNo(payment.getOrderNo() != null ? payment.getOrderNo() : "")
                    .setAmount(payment.getAmount() != null ? payment.getAmount().toPlainString() : "")
                    .setCurrency(payment.getCurrency() != null ? payment.getCurrency() : "")
                    .setStatus(payment.getStatus() != null ? payment.getStatus() : "")
                    .setPaymentMethod(payment.getPaymentMethod() != null ? payment.getPaymentMethod() : "")
                    .setThirdPartyTxId(payment.getThirdPartyTxId() != null ? payment.getThirdPartyTxId() : "");
            if (payment.getPaidAt() != null) {
                builder.setPaidAt(payment.getPaidAt().toString());
            }
            for (PaymentTransaction tx : transactions) {
                builder.addTransactions(toTransactionMessage(tx));
            }
            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to get payment detail {}", request.getId(), e);
            responseObserver.onError(io.grpc.Status.NOT_FOUND.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void createPayment(CreatePaymentRequest request,
                              StreamObserver<com.deepcommerce.proto.payment.Payment> responseObserver) {
        try {
            Payment payment = new Payment();
            payment.setPaymentNo(request.getPaymentNo() != null && !request.getPaymentNo().isEmpty()
                    ? request.getPaymentNo()
                    : java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 20).toUpperCase());
            payment.setOrderNo(request.getOrderNo());
            if (request.getAmount() != null && !request.getAmount().isEmpty()) {
                payment.setAmount(new BigDecimal(request.getAmount()));
            }
            payment.setCurrency(request.getCurrency());
            payment.setStatus(request.getStatus());
            payment.setPaymentMethod(request.getPaymentMethod());
            Payment saved = paymentRepository.save(payment);
            responseObserver.onNext(toPaymentMessage(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to create payment", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void updatePaymentStatus(UpdatePaymentStatusRequest request,
                                    StreamObserver<com.deepcommerce.proto.payment.Payment> responseObserver) {
        try {
            Payment payment = paymentRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("Payment not found: " + request.getId()));
            payment.setStatus(request.getStatus());
            Payment saved = paymentRepository.save(payment);
            responseObserver.onNext(toPaymentMessage(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to update payment status {}", request.getId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void refundPayment(RefundPaymentRequest request,
                              StreamObserver<com.deepcommerce.proto.payment.Payment> responseObserver) {
        try {
            Payment payment = paymentRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("Payment not found: " + request.getId()));
            BigDecimal amount = request.getAmount() != null && !request.getAmount().isEmpty()
                    ? new BigDecimal(request.getAmount()) : payment.getAmount();
            paymentService.refund(payment.getId(), amount, request.getReason());
            Payment updated = paymentRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("Payment not found after refund: " + request.getId()));
            responseObserver.onNext(toPaymentMessage(updated));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to refund payment {}", request.getId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void listPaymentTransactions(ListPaymentTransactionsRequest request,
                                        StreamObserver<ListPaymentTransactionsResponse> responseObserver) {
        try {
            List<PaymentTransaction> transactions = paymentTransactionRepository.findByPaymentIdOrderByCreatedAtDesc(request.getPaymentId());
            ListPaymentTransactionsResponse.Builder builder = ListPaymentTransactionsResponse.newBuilder();
            for (PaymentTransaction tx : transactions) {
                builder.addTransactions(toTransactionMessage(tx));
            }
            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to list payment transactions for {}", request.getPaymentId(), e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    private PaymentResponse toPaymentResponse(Payment payment) {
        PaymentResponse.Builder builder = PaymentResponse.newBuilder()
                .setPaymentId(payment.getPaymentNo() != null ? payment.getPaymentNo() : "")
                .setOrderId(payment.getOrderNo() != null ? payment.getOrderNo() : "")
                .setStatus(payment.getStatus() != null ? payment.getStatus() : "")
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

    private com.deepcommerce.proto.payment.Payment toPaymentMessage(Payment payment) {
        com.deepcommerce.proto.payment.Payment.Builder builder = com.deepcommerce.proto.payment.Payment.newBuilder()
                .setId(payment.getId() != null ? payment.getId() : 0L)
                .setPaymentNo(payment.getPaymentNo() != null ? payment.getPaymentNo() : "")
                .setOrderNo(payment.getOrderNo() != null ? payment.getOrderNo() : "")
                .setAmount(payment.getAmount() != null ? payment.getAmount().toPlainString() : "")
                .setCurrency(payment.getCurrency() != null ? payment.getCurrency() : "")
                .setStatus(payment.getStatus() != null ? payment.getStatus() : "")
                .setPaymentMethod(payment.getPaymentMethod() != null ? payment.getPaymentMethod() : "")
                .setThirdPartyTxId(payment.getThirdPartyTxId() != null ? payment.getThirdPartyTxId() : "");
        if (payment.getPaidAt() != null) {
            builder.setPaidAt(payment.getPaidAt().toString());
        }
        if (payment.getCreatedAt() != null) {
            builder.setCreatedAt(payment.getCreatedAt().toString());
        }
        if (payment.getUpdatedAt() != null) {
            builder.setUpdatedAt(payment.getUpdatedAt().toString());
        }
        return builder.build();
    }

    private com.deepcommerce.proto.payment.PaymentTransaction toTransactionMessage(PaymentTransaction tx) {
        com.deepcommerce.proto.payment.PaymentTransaction.Builder builder = com.deepcommerce.proto.payment.PaymentTransaction.newBuilder()
                .setId(tx.getId() != null ? tx.getId() : 0L)
                .setPaymentId(tx.getPaymentId() != null ? tx.getPaymentId() : 0L)
                .setTxNo(tx.getTxNo() != null ? tx.getTxNo() : "")
                .setType(tx.getType() != null ? tx.getType() : "")
                .setStatus(tx.getStatus() != null ? tx.getStatus() : "")
                .setAmount(tx.getAmount() != null ? tx.getAmount().toPlainString() : "")
                .setCurrency(tx.getCurrency() != null ? tx.getCurrency() : "")
                .setGatewayResponse(tx.getGatewayResponse() != null ? tx.getGatewayResponse() : "");
        if (tx.getCreatedAt() != null) {
            builder.setCreatedAt(tx.getCreatedAt().toString());
        }
        return builder.build();
    }
}
