package com.deepcommerce.care.domain.repository;

import com.deepcommerce.care.domain.entity.CareTicketComment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface CareTicketCommentRepository extends JpaRepository<CareTicketComment, Long> {
    List<CareTicketComment> findByTicketIdOrderByCreatedAtDesc(Long ticketId);
}
