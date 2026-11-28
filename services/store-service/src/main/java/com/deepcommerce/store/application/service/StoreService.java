package com.deepcommerce.store.application.service;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.store.domain.entity.Store;
import com.deepcommerce.store.domain.repository.StoreRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class StoreService {
    private final StoreRepository repository;

    public Store findById(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Store not found"));
    }

    public Page<Store> list(Pageable pageable) {
        return repository.findAll(pageable);
    }

    public List<Store> findByCountry(String country) {
        return repository.findByCountryAndActiveTrue(country);
    }

    public List<Store> findByStatus(String status) {
        return repository.findByStatus(status);
    }

    @Transactional
    public Store create(Store store) {
        return repository.save(store);
    }

    @Transactional
    public Store update(Long id, Store update) {
        Store store = findById(id);
        if (update.getName() != null) store.setName(update.getName());
        if (update.getAddress() != null) store.setAddress(update.getAddress());
        if (update.isPickup() != store.isPickup()) store.setPickup(update.isPickup());
        if (update.isBsaod() != store.isBsaod()) store.setBsaod(update.isBsaod());
        if (update.getServices() != null) store.setServices(update.getServices());
        if (update.getLeadTime() != null) store.setLeadTime(update.getLeadTime());
        if (update.isActive() != store.isActive()) store.setActive(update.isActive());
        if (update.getOpeningHours() != null) store.setOpeningHours(update.getOpeningHours());
        if (update.getStatus() != null) store.setStatus(update.getStatus());
        return repository.save(store);
    }
}
