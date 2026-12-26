package com.deepcommerce.adminbff.infrastructure.client;

import com.deepcommerce.proto.payment.*;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

class PaymentAdminGrpcTest extends AdminGrpcContract<PaymentAdminClient> {
    PaymentAdminGrpcTest() {
        super(new PaymentAdminClient(), PaymentAdminServiceGrpc::newBlockingStub);
    }

    @Test
    void listPayments() throws IOException {
        var request = ListPaymentsRequest.newBuilder().setPage(3).setSize(17).setStatus("OPEN")
                .setOrderNo("ORD-431").build();
        var first = Payment.newBuilder().setId(431L).build();
        var second = Payment.newBuilder().setId(207L).build();
        var reply = ListAdminPaymentsResponse.newBuilder()
                .addPayments(first).addPayments(second).build();
        check(PaymentAdminServiceGrpc.getListPaymentsMethod(), request, reply,
                () -> client.listPayments(3, 17, "OPEN", "ORD-431"),
                List.of(first, second), List.of());
    }

    @Test
    void getPayment() throws IOException {
        var request = GetPaymentRequest.newBuilder().setId(431L).build();
        var reply = Payment.newBuilder().setId(431L).build();
        check(PaymentAdminServiceGrpc.getGetPaymentMethod(), request, reply,
                () -> client.getPayment(431L),
                reply, null);
    }

    @Test
    void getPaymentDetail() throws IOException {
        var request = GetPaymentRequest.newBuilder().setId(431L).build();
        var reply = PaymentDetail.newBuilder().setId(431L).build();
        check(PaymentAdminServiceGrpc.getGetPaymentDetailMethod(), request, reply,
                () -> client.getPaymentDetail(431L),
                reply, null);
    }

    @Test
    void createPayment() throws IOException {
        var request = CreatePaymentRequest.newBuilder().setPaymentNo("payment-no-31")
                .setOrderNo("ORD-431").setAmount("19.90").setCurrency("CNY").build();
        var reply = Payment.newBuilder().setId(431L).build();
        check(PaymentAdminServiceGrpc.getCreatePaymentMethod(), request, reply,
                () -> client.createPayment(request),
                reply, null);
    }

    @Test
    void updatePaymentStatus() throws IOException {
        var request = UpdatePaymentStatusRequest.newBuilder().setId(431L).setStatus("OPEN").build();
        var reply = Payment.newBuilder().setId(431L).build();
        check(PaymentAdminServiceGrpc.getUpdatePaymentStatusMethod(), request, reply,
                () -> client.updatePaymentStatus(431L, "OPEN"),
                reply, null);
    }

    @Test
    void refundPayment() throws IOException {
        var request = RefundPaymentRequest.newBuilder().setId(431L).setAmount("19.90")
                .setReason("reason-31").build();
        var reply = Payment.newBuilder().setId(431L).build();
        check(PaymentAdminServiceGrpc.getRefundPaymentMethod(), request, reply,
                () -> client.refundPayment(431L, "19.90", "reason-31"),
                reply, null);
    }

    @Test
    void listPaymentTransactions() throws IOException {
        var request = ListPaymentTransactionsRequest.newBuilder().setPaymentId(431L).build();
        var first = PaymentTransaction.newBuilder().setId(431L).build();
        var second = PaymentTransaction.newBuilder().setId(207L).build();
        var reply = ListPaymentTransactionsResponse.newBuilder()
                .addTransactions(first).addTransactions(second).build();
        check(PaymentAdminServiceGrpc.getListPaymentTransactionsMethod(), request, reply,
                () -> client.listPaymentTransactions(431L),
                List.of(first, second), List.of());
    }
}
