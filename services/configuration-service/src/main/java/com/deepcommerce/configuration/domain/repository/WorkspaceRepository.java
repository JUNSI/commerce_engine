package com.deepcommerce.configuration.domain.repository;

import com.deepcommerce.configuration.domain.entity.Workspace;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface WorkspaceRepository extends JpaRepository<Workspace, String> {
    List<Workspace> findAllByOrderByTypeAscIdAsc();
    List<Workspace> findByTenantId(String tenantId);
}
