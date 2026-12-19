package com.deepcommerce.configuration.domain.repository;

import com.deepcommerce.configuration.domain.entity.WorkspaceMembership;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface WorkspaceMembershipRepository extends JpaRepository<WorkspaceMembership, Long> {
    List<WorkspaceMembership> findBySubject(String subject);
    boolean existsByWorkspaceIdAndSubject(String workspaceId, String subject);
}
