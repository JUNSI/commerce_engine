package com.deepcommerce.address.application.service;

import com.deepcommerce.address.domain.entity.Address;
import com.deepcommerce.address.domain.repository.AddressRepository;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AddressService {
    private final AddressRepository repository;

    public Address findById(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Address not found: " + id));
    }

    public Address findByAddressNo(String addressNo) {
        return repository.findByAddressNo(addressNo)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Address not found: " + addressNo));
    }

    public List<Address> findByCustomer(String customerId, String type) {
        return repository.findByCustomerIdAndTypeAndStatus(customerId, type != null ? type : "SHIPPING", "ACTIVE");
    }

    public Address findDefaultAddress(String customerId, String type) {
        List<Address> defaults = repository.findByCustomerIdAndTypeAndIsDefaultTrue(customerId, type != null ? type : "SHIPPING");
        return defaults.isEmpty() ? null : defaults.get(0);
    }

    @Transactional
    public Address create(Address address) {
        address.setAddressNo("ADR" + UUID.randomUUID().toString().replace("-", "").substring(0, 14).toUpperCase());
        address.setStatus("ACTIVE");
        if (address.getIsDefault() != null && address.getIsDefault()) {
            clearDefaultFlag(address.getCustomerId(), address.getType());
        }
        return repository.save(address);
    }

    @Transactional
    public Address update(Long id, Address update) {
        Address address = findById(id);
        if (update.getRecipientName() != null) address.setRecipientName(update.getRecipientName());
        if (update.getPhone() != null) address.setPhone(update.getPhone());
        if (update.getCountryCode() != null) address.setCountryCode(update.getCountryCode());
        if (update.getProvince() != null) address.setProvince(update.getProvince());
        if (update.getCity() != null) address.setCity(update.getCity());
        if (update.getDistrict() != null) address.setDistrict(update.getDistrict());
        if (update.getStreet() != null) address.setStreet(update.getStreet());
        if (update.getDetail() != null) address.setDetail(update.getDetail());
        if (update.getPostalCode() != null) address.setPostalCode(update.getPostalCode());
        if (update.getLatitude() != null) address.setLatitude(update.getLatitude());
        if (update.getLongitude() != null) address.setLongitude(update.getLongitude());
        if (update.getLabel() != null) address.setLabel(update.getLabel());
        if (update.getIsDefault() != null) {
            if (update.getIsDefault()) {
                clearDefaultFlag(address.getCustomerId(), address.getType());
            }
            address.setIsDefault(update.getIsDefault());
        }
        return repository.save(address);
    }

    @Transactional
    public void delete(Long id) {
        Address address = findById(id);
        address.setStatus("INACTIVE");
        repository.save(address);
    }

    @Transactional
    public Address setDefault(Long id) {
        Address address = findById(id);
        clearDefaultFlag(address.getCustomerId(), address.getType());
        address.setIsDefault(true);
        return repository.save(address);
    }

    @Transactional
    public Address verifyAddress(Long id, String source) {
        Address address = findById(id);
        address.setVerified(true);
        address.setVerificationSource(source);
        return repository.save(address);
    }

    @Transactional
    public Address normalize(Long id) {
        Address address = findById(id);
        address.setProvince(normalizeRegion(address.getProvince()));
        address.setCity(normalizeRegion(address.getCity()));
        address.setDistrict(normalizeRegion(address.getDistrict()));
        address.setStreet(address.getStreet() != null ? address.getStreet().trim().replaceAll("\\s+", " ") : null);
        address.setDetail(address.getDetail() != null ? address.getDetail().trim().replaceAll("\\s+", " ") : null);
        return repository.save(address);
    }

    private String normalizeRegion(String region) {
        if (region == null) return null;
        return region.trim()
                .replaceAll("[省市区县]$", "")
                .replaceAll("\\s+", "");
    }

    private void clearDefaultFlag(String customerId, String type) {
        List<Address> defaults = repository.findByCustomerIdAndTypeAndIsDefaultTrue(customerId, type != null ? type : "SHIPPING");
        for (Address a : defaults) {
            a.setIsDefault(false);
            repository.save(a);
        }
    }
}
