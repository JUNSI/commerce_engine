package com.deepcommerce.care.application.service;

import com.deepcommerce.care.domain.entity.CareTicket;
import com.deepcommerce.care.domain.repository.CareTicketRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CareTicketService {
    private final CareTicketRepository repository;

    public CareTicket findById(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Ticket not found"));
    }

    public Page<CareTicket> list(Pageable pageable) {
        return repository.findAll(pageable);
    }

    public List<CareTicket> findByStatus(String status) {
        return repository.findByStatus(status);
    }

    @Transactional
    public CareTicket create(CareTicket ticket) {
        ticket.setTicketNo("TKT" + UUID.randomUUID().toString().replace("-", "").substring(0, 14).toUpperCase());
        ticket.setStatus("Open");
        return repository.save(ticket);
    }

    @Transactional
    public CareTicket update(Long id, CareTicket update) {
        CareTicket ticket = findById(id);
        if (update.getStatus() != null) {
            validateTransition(ticket.getStatus(), update.getStatus());
            ticket.setStatus(update.getStatus());
        }
        if (update.getAssignedTo() != null) ticket.setAssignedTo(update.getAssignedTo());
        if (update.getDescription() != null) ticket.setDescription(update.getDescription());
        if (update.getPriority() != null) ticket.setPriority(update.getPriority());
        return repository.save(ticket);
    }

    private static final Map<String, Set<String>> ALLOWED_TRANSITIONS = Map.of(
            "Open", Set.of("InProgress", "Cancelled"),
            "InProgress", Set.of("Resolved", "Escalated", "Cancelled"),
            "Resolved", Set.of("Closed", "Reopened"),
            "Escalated", Set.of("Resolved", "Closed"),
            "Reopened", Set.of("InProgress", "Resolved", "Cancelled"),
            "Closed", Set.of("Reopened"),
            "Cancelled", Set.of()
    );

    private void validateTransition(String from, String to) {
        if (from.equals(to)) return;
        Set<String> allowed = ALLOWED_TRANSITIONS.getOrDefault(from, Set.of());
        if (!allowed.contains(to)) {
            throw new DcException(DcErrorCode.INVALID_STATE_TRANSITION,
                    "Invalid care ticket transition: " + from + " -> " + to);
        }
    }
}
