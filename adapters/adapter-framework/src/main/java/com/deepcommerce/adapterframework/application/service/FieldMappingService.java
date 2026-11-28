package com.deepcommerce.adapterframework.application.service;

import com.deepcommerce.adapterframework.domain.entity.FieldMapping;
import com.deepcommerce.adapterframework.domain.repository.FieldMappingRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class FieldMappingService {
    private final FieldMappingRepository repository;

    public List<FieldMapping> list(String adapterType, String vendor) {
        if (adapterType != null && vendor != null) {
            return repository.findByAdapterTypeAndVendor(adapterType, vendor);
        }
        return repository.findAll();
    }

    @Transactional
    public FieldMapping save(FieldMapping mapping) {
        return repository.save(mapping);
    }

    @Transactional
    public void delete(Long id) {
        repository.deleteById(id);
    }
}
