package com.deepcommerce.catalog;

import com.deepcommerce.catalog.application.service.CatalogSearchService;
import com.deepcommerce.catalog.domain.entity.Product;
import com.deepcommerce.catalog.domain.repository.ProductRepository;
import com.deepcommerce.catalog.domain.search.ProductDocument;
import com.deepcommerce.catalog.domain.search.ProductSearchRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CatalogSearchServiceTest {
    @Mock
    private ProductSearchRepository search;

    @Mock
    private ProductRepository products;

    @InjectMocks
    private CatalogSearchService service;

    @Test
    void usesDatabaseForNameAfterSearchFailureAndReturnsToSearchOnRecovery() {
        String name = "Test product";
        Product product = new Product();
        product.setId(42L);
        product.setSku("TEST-SKU");
        product.setName(name);
        product.setCategory("watches");
        product.setBrand("Test Maison");
        product.setPrice(new BigDecimal("123.45"));
        product.setDescription("Fixture description");
        product.setTags("fixture");
        product.setStatus("ACTIVE");
        ProductDocument recovered = new ProductDocument();
        recovered.setId(84L);
        when(search.findByNameContaining(name))
                .thenThrow(new DataAccessResourceFailureException("Search fixture unavailable"))
                .thenReturn(List.of(recovered));
        when(products.findByNameContainingIgnoreCase(name)).thenReturn(List.of(product));

        assertThat(service.searchByName(name)).singleElement().satisfies(result -> {
            assertThat(result.getId()).isEqualTo(product.getId());
            assertThat(result.getSku()).isEqualTo(product.getSku());
            assertThat(result.getName()).isEqualTo(name);
            assertThat(result.getCategory()).isEqualTo(product.getCategory());
            assertThat(result.getBrand()).isEqualTo(product.getBrand());
            assertThat(result.getPrice()).isEqualByComparingTo(product.getPrice());
            assertThat(result.getDescription()).isEqualTo(product.getDescription());
            assertThat(result.getTags()).isEqualTo(product.getTags());
            assertThat(result.getStatus()).isEqualTo(product.getStatus());
        });
        assertThat(service.isEsHealthy()).isFalse();

        service.markEsHealthy(true);

        assertThat(service.isEsHealthy()).isTrue();
        assertThat(service.searchByName(name)).containsExactly(recovered);
    }

    @Test
    void preservesCategoryFilterWhenSearchIsUnavailable() {
        Product product = new Product();
        product.setId(42L);
        product.setCategory("watches");
        when(search.findByCategory("watches"))
                .thenThrow(new DataAccessResourceFailureException("Search fixture unavailable"));
        when(products.findByCategory("watches")).thenReturn(List.of(product));

        assertThat(service.searchByCategory("watches")).singleElement()
                .extracting(ProductDocument::getCategory).isEqualTo("watches");
    }

    @Test
    void preservesBrandFilterWhenSearchIsUnavailable() {
        Product product = new Product();
        product.setId(42L);
        product.setBrand("Test Maison");
        when(search.findByBrand("Test Maison"))
                .thenThrow(new DataAccessResourceFailureException("Search fixture unavailable"));
        when(products.findByBrand("Test Maison")).thenReturn(List.of(product));

        assertThat(service.searchByBrand("Test Maison")).singleElement()
                .extracting(ProductDocument::getBrand).isEqualTo("Test Maison");
    }

    @Test
    void doesNotTreatHealthyEmptyResultsAsDependencyFailure() {
        when(search.findByNameContaining("unknown")).thenReturn(List.of());
        when(search.findByCategory("unknown")).thenReturn(List.of());
        when(search.findByBrand("unknown")).thenReturn(List.of());

        assertThat(service.searchByName("unknown")).isEmpty();
        assertThat(service.searchByCategory("unknown")).isEmpty();
        assertThat(service.searchByBrand("unknown")).isEmpty();
        assertThat(service.isEsHealthy()).isTrue();
        verifyNoInteractions(products);
    }
}
