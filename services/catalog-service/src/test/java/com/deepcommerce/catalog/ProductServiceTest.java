package com.deepcommerce.catalog;

import com.deepcommerce.catalog.adapter.amqp.CatalogEventPublisher;
import com.deepcommerce.catalog.application.service.ProductService;
import com.deepcommerce.catalog.domain.repository.ProductRepository;
import com.deepcommerce.catalog.infrastructure.event.ProductEventListener;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ProductServiceTest {

    @Mock
    private ProductRepository repository;

    @Mock
    private CatalogEventPublisher eventPublisher;

    @Mock
    private ProductEventListener eventListener;

    @InjectMocks
    private ProductService service;

    @Test
    void shouldCreateEntity() {
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        var entity = service.createProduct("SKU001", "Test Product", "Category", "Brand", null, null, null, null, null);
        assertThat(entity).isNotNull();
        assertThat(entity.getSku()).isEqualTo("SKU001");
    }
}
