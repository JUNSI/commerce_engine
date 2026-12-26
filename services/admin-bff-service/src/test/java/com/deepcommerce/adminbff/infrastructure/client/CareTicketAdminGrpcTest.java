package com.deepcommerce.adminbff.infrastructure.client;

import com.deepcommerce.proto.care.*;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

class CareTicketAdminGrpcTest extends AdminGrpcContract<CareTicketAdminClient> {
    CareTicketAdminGrpcTest() {
        super(new CareTicketAdminClient(), CareTicketAdminServiceGrpc::newBlockingStub);
    }

    @Test
    void listCareTickets() throws IOException {
        var request = ListCareTicketsRequest.newBuilder().setPage(3).setSize(17).setStatus("OPEN")
                .setSearch("search-31").build();
        var first = CareTicket.newBuilder().setId(431L).build();
        var second = CareTicket.newBuilder().setId(207L).build();
        var reply = ListCareTicketsResponse.newBuilder()
                .addTickets(first).addTickets(second).setPage(3).setSize(17).setTotal(99).build();
        check(CareTicketAdminServiceGrpc.getListCareTicketsMethod(), request, reply,
                () -> client.listCareTickets(3, 17, "OPEN", "search-31"),
                reply, ListCareTicketsResponse.newBuilder().setPage(3).setSize(17).build());
    }

    @Test
    void getCareTicket() throws IOException {
        var request = GetCareTicketRequest.newBuilder().setId(431L).build();
        var reply = CareTicket.newBuilder().setId(431L).build();
        check(CareTicketAdminServiceGrpc.getGetCareTicketMethod(), request, reply,
                () -> client.getCareTicket(431L),
                reply, null);
    }

    @Test
    void createCareTicket() throws IOException {
        var request = CreateCareTicketRequest.newBuilder().setTicketNo("ticket-no-31")
                .setOrderNo("ORD-431").setCustomerId("C-7").setType("type-31").build();
        var reply = CareTicket.newBuilder().setId(431L).build();
        check(CareTicketAdminServiceGrpc.getCreateCareTicketMethod(), request, reply,
                () -> client.createCareTicket(request),
                reply, null);
    }

    @Test
    void updateCareTicket() throws IOException {
        var request = UpdateCareTicketRequest.newBuilder().setId(431L).setTicketNo("ticket-no-31")
                .setOrderNo("ORD-431").setCustomerId("C-7").build();
        var reply = CareTicket.newBuilder().setId(431L).build();
        check(CareTicketAdminServiceGrpc.getUpdateCareTicketMethod(), request, reply,
                () -> client.updateCareTicket(request),
                reply, null);
    }

    @Test
    void updateCareTicketStatus() throws IOException {
        var request = UpdateCareTicketStatusRequest.newBuilder().setId(431L).setStatus("OPEN").build();
        var reply = CareTicket.newBuilder().setId(431L).build();
        check(CareTicketAdminServiceGrpc.getUpdateCareTicketStatusMethod(), request, reply,
                () -> client.updateCareTicketStatus(431L, "OPEN"),
                reply, null);
    }

    @Test
    void bulkUpdateCareTicketStatus() throws IOException {
        var request = BulkUpdateCareTicketStatusRequest.newBuilder().addAllIds(List.of(431L, 207L))
                .setStatus("OPEN").build();
        var first = CareTicket.newBuilder().setId(431L).build();
        var second = CareTicket.newBuilder().setId(207L).build();
        var reply = BulkUpdateCareTicketStatusResponse.newBuilder()
                .addTickets(first).addTickets(second).build();
        check(CareTicketAdminServiceGrpc.getBulkUpdateCareTicketStatusMethod(), request, reply,
                () -> client.bulkUpdateCareTicketStatus(List.of(431L, 207L), "OPEN"),
                List.of(first, second), List.of());
    }

    @Test
    void listCareTicketComments() throws IOException {
        var request = ListCareTicketCommentsRequest.newBuilder().setTicketId(431L).build();
        var first = CareTicketComment.newBuilder().setId(431L).build();
        var second = CareTicketComment.newBuilder().setId(207L).build();
        var reply = ListCareTicketCommentsResponse.newBuilder()
                .addComments(first).addComments(second).build();
        check(CareTicketAdminServiceGrpc.getListCareTicketCommentsMethod(), request, reply,
                () -> client.listCareTicketComments(431L),
                List.of(first, second), List.of());
    }

    @Test
    void addCareTicketComment() throws IOException {
        var request = AddCareTicketCommentRequest.newBuilder().setTicketId(431L).setAuthor("author-31")
                .setContent("content-31").build();
        var reply = CareTicketComment.newBuilder().setId(431L).build();
        check(CareTicketAdminServiceGrpc.getAddCareTicketCommentMethod(), request, reply,
                () -> client.addCareTicketComment(431L, "author-31", "content-31"),
                reply, null);
    }
}
