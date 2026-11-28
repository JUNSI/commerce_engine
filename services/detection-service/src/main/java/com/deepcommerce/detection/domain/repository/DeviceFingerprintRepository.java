package com.deepcommerce.detection.domain.repository;

import com.deepcommerce.detection.domain.entity.DeviceFingerprint;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface DeviceFingerprintRepository extends JpaRepository<DeviceFingerprint, Long> {
    Optional<DeviceFingerprint> findByFingerprint(String fingerprint);
}
