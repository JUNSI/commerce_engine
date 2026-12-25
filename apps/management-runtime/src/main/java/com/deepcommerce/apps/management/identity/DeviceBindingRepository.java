package com.deepcommerce.apps.management.identity;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface DeviceBindingRepository extends JpaRepository<DeviceBinding, Long> {
    Optional<DeviceBinding> findByDeviceId(String deviceId);
    List<DeviceBinding> findByTenantIdOrderByBoundAtDesc(String tenantId);
}
