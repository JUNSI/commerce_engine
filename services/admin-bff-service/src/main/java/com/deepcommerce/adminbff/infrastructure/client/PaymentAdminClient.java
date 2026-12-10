package com.deepcommerce.adminbff.infrastructure.client;

import com.deepcommerce.proto.payment.*;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.client.inject.GrpcClient;
import org.springframework.stereotype.Component;

import java.util.List;

@Slf4j
@Component
public class PaymentAdminClient {

    @GrpcClient("payment-service")
    private PaymentAdminServiceGrpc.PaymentAdminServiceBlockingStub paymentStub;

    public List<Payment> listPayments(int page, int size, String status, String orderNo) {
        try {
            ListPaymentsRequest.Builder builder = ListPaymentsRequest.newBuilder()
                    .setPage(page)
                    .setSize(size);
            if (status != null) builder.setStatus(status);
            if (orderNo != null) builder.setOrderNo(orderNo);
            return paymentStub.listPayments(builder.build()).getPaymentsList();
        } catch (Exception e) {
            log.warn("Failed to list payments: {}", e.getMessage());
            return List.of();
        }
    }

    public Payment getPayment(Long id) {
        try {
            GetPaymentRequest req = GetPaymentRequest.newBuilder().setId(id).build();
            return paymentStub.getPayment(req);
        } catch (Exception e) {
            log.warn("Failed to get payment: {}", e.getMessage());
            return null;
        }
    }

    public PaymentDetail getPaymentDetail(Long id) {
        try {
            GetPaymentRequest req = GetPaymentRequest.newBuilder().setId(id).build();
            return paymentStub.getPaymentDetail(req);
        } catch (Exception e) {
            log.warn("Failed to get payment detail: {}", e.getMessage());
            return null;
        }
    }

    public Payment createPayment(CreatePaymentRequest req) {
        try {
            return paymentStub.createPayment(req);
        } catch (Exception e) {
            log.warn("Failed to create payment: {}", e.getMessage());
            return null;
        }
    }

    public Payment updatePaymentStatus(Long id, String status) {
        try {
            UpdatePaymentStatusRequest req = UpdatePaymentStatusRequest.newBuilder()
                    .setId(id)
                    .setStatus(status)
                    .build();
            return paymentStub.updatePaymentStatus(req);
        } catch (Exception e) {
            log.warn("Failed to update payment status: {}", e.getMessage());
            return null;
        }
    }

    public Payment refundPayment(Long id, String amount, String reason) {
        try {
            RefundPaymentRequest req = RefundPaymentRequest.newBuilder()
                    .setId(id)
                    .setAmount(amount != null ? amount : "")
                    .setReason(reason != null ? reason : "")
                    .build();
            return paymentStub.refundPayment(req);
        } catch (Exception e) {
            log.warn("Failed to refund payment: {}", e.getMessage());
            return null;
        }
    }

    public List<PaymentTransaction> listPaymentTransactions(Long paymentId) {
        try {
            ListPaymentTransactionsRequest req = ListPaymentTransactionsRequest.newBuilder()
                    .setPaymentId(paymentId)
                    .build();
            return paymentStub.listPaymentTransactions(req).getTransactionsList();
        } catch (Exception e) {
            log.warn("Failed to list payment transactions: {}", e.getMessage());
            return List.of();
        }
    }
}
