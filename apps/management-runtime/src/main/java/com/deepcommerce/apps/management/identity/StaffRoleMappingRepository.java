package com.deepcommerce.apps.management.identity;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface StaffRoleMappingRepository extends JpaRepository<StaffRoleMapping, Long> {

    List<StaffRoleMapping> findByExternalId(String externalId);

    @Modifying
    @Query("delete from StaffRoleMapping m where m.externalId = :externalId")
    void deleteByExternalId(@Param("externalId") String externalId);
}
