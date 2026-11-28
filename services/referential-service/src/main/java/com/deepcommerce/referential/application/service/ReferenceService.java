package com.deepcommerce.referential.application.service;

import com.deepcommerce.referential.domain.entity.Reference;
import com.deepcommerce.referential.domain.repository.ReferenceRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ReferenceService {
    private final ReferenceRepository repository;

    public Reference findById(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new RuntimeException("Reference not found: " + id));
    }

    @Transactional
    public Reference create() {
        Reference entity = new Reference();
        return repository.save(entity);
    }
}
