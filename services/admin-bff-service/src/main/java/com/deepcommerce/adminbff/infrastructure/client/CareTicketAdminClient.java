package com.deepcommerce.adminbff.infrastructure.client;

import com.deepcommerce.proto.care.*;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.client.inject.GrpcClient;
import org.springframework.stereotype.Component;

import java.util.List;

@Slf4j
@Component
public class CareTicketAdminClient {

    @GrpcClient("care-service")
    private CareTicketAdminServiceGrpc.CareTicketAdminServiceBlockingStub careTicketStub;

    public ListCareTicketsResponse listCareTickets(int page, int size, String status, String search) {
        try {
            ListCareTicketsRequest.Builder builder = ListCareTicketsRequest.newBuilder()
                    .setPage(page)
                    .setSize(size);
            if (status != null) builder.setStatus(status);
            if (search != null) builder.setSearch(search);
            return careTicketStub.listCareTickets(builder.build());
        } catch (Exception e) {
            log.warn("Failed to list care tickets: {}", e.getMessage());
            return ListCareTicketsResponse.newBuilder().setTotal(0).setPage(page).setSize(size).build();
        }
    }

    public ListCareTicketsResponse listCareTicketsStrict(int page, int size, String status, String search) {
        try {
            ListCareTicketsRequest.Builder builder = ListCareTicketsRequest.newBuilder()
                    .setPage(page)
                    .setSize(size);
            if (status != null) builder.setStatus(status);
            if (search != null) builder.setSearch(search);
            return careTicketStub.listCareTickets(builder.build());
        } catch (Exception e) {
            log.warn("Failed to list care tickets: {}", e.getMessage());
            return null;
        }
    }

    public CareTicket getCareTicket(Long id) {
        try {
            GetCareTicketRequest req = GetCareTicketRequest.newBuilder().setId(id).build();
            return careTicketStub.getCareTicket(req);
        } catch (Exception e) {
            log.warn("Failed to get care ticket: {}", e.getMessage());
            return null;
        }
    }

    public CareTicket createCareTicket(CreateCareTicketRequest req) {
        try {
            return careTicketStub.createCareTicket(req);
        } catch (Exception e) {
            log.warn("Failed to create care ticket: {}", e.getMessage());
            return null;
        }
    }

    public CareTicket updateCareTicket(UpdateCareTicketRequest req) {
        try {
            return careTicketStub.updateCareTicket(req);
        } catch (Exception e) {
            log.warn("Failed to update care ticket: {}", e.getMessage());
            return null;
        }
    }

    public CareTicket updateCareTicketStatus(Long id, String status) {
        try {
            UpdateCareTicketStatusRequest req = UpdateCareTicketStatusRequest.newBuilder()
                    .setId(id)
                    .setStatus(status)
                    .build();
            return careTicketStub.updateCareTicketStatus(req);
        } catch (Exception e) {
            log.warn("Failed to update care ticket status: {}", e.getMessage());
            return null;
        }
    }

    public List<CareTicket> bulkUpdateCareTicketStatus(List<Long> ids, String status) {
        try {
            BulkUpdateCareTicketStatusRequest req = BulkUpdateCareTicketStatusRequest.newBuilder()
                    .addAllIds(ids)
                    .setStatus(status)
                    .build();
            return careTicketStub.bulkUpdateCareTicketStatus(req).getTicketsList();
        } catch (Exception e) {
            log.warn("Failed to bulk update care ticket status: {}", e.getMessage());
            return List.of();
        }
    }

    public List<CareTicketComment> listCareTicketComments(Long ticketId) {
        List<CareTicketComment> strict = listCareTicketCommentsStrict(ticketId);
        return strict == null ? List.of() : strict;
    }

    public List<CareTicketComment> listCareTicketCommentsStrict(Long ticketId) {
        try {
            ListCareTicketCommentsRequest req = ListCareTicketCommentsRequest.newBuilder().setTicketId(ticketId).build();
            return careTicketStub.listCareTicketComments(req).getCommentsList();
        } catch (Exception e) {
            log.warn("Failed to list care ticket comments: {}", e.getMessage());
            return null;
        }
    }

    public CareTicketComment addCareTicketComment(Long ticketId, String author, String content) {
        try {
            AddCareTicketCommentRequest req = AddCareTicketCommentRequest.newBuilder()
                    .setTicketId(ticketId)
                    .setAuthor(author)
                    .setContent(content)
                    .build();
            return careTicketStub.addCareTicketComment(req);
        } catch (Exception e) {
            log.warn("Failed to add care ticket comment: {}", e.getMessage());
            return null;
        }
    }
}
