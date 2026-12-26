package com.deepcommerce.configuration.domain.repository;

import com.deepcommerce.configuration.domain.entity.WorkspaceCapabilityGrant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface WorkspaceCapabilityGrantRepository extends JpaRepository<WorkspaceCapabilityGrant, Long> {
    List<WorkspaceCapabilityGrant> findByWorkspaceIdOrderByFeatureKeyAscChannelTypeAsc(String workspaceId);
    List<WorkspaceCapabilityGrant> findByWorkspaceIdAndBrandIdOrderByFeatureKeyAscChannelTypeAsc(String workspaceId, String brandId);
    boolean existsByWorkspaceIdAndFeatureKeyAndChannelType(String workspaceId, String featureKey, String channelType);
}
