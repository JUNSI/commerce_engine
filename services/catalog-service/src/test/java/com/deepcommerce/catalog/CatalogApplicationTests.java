package com.deepcommerce.catalog;

import com.deepcommerce.catalog.application.service.CatalogSearchService;
import com.deepcommerce.catalog.application.service.ProductService;
import com.deepcommerce.catalog.domain.entity.Product;
import com.deepcommerce.catalog.domain.mongo.ProductMongoRepository;
import com.deepcommerce.catalog.domain.repository.ProductRepository;
import com.deepcommerce.catalog.domain.search.ProductDocument;
import com.deepcommerce.catalog.domain.search.ProductSearchRepository;
import com.deepcommerce.catalog.infrastructure.event.ProductEventListener;
import com.deepcommerce.platform.outbox.OutboxEvent;
import com.deepcommerce.platform.outbox.OutboxEventRepository;
import com.deepcommerce.platform.trace.TraceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class CatalogApplicationTests {
    @Container
    static final GenericContainer<?> elasticsearch = new GenericContainer<>("elasticsearch:8.11.0")
            .withEnv("discovery.type", "single-node")
            .withEnv("xpack.security.enabled", "false")
            .withEnv("node.store.allow_mmap", "false")
            .withEnv("ES_JAVA_OPTS", "-Xms512m -Xmx512m")
            .withExposedPorts(9200)
            .waitingFor(Wait.forHttp("/_cluster/health?wait_for_status=yellow").forStatusCode(200))
            .withStartupTimeout(Duration.ofMinutes(2));

    // Exercise the same LIKE escape rules as the deployed Hibernate MySQL dialect.
    @Container
    static final MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0.29");

    @Container
    static final GenericContainer<?> mongo = new GenericContainer<>("mongo:6.0").withExposedPorts(27017);

    @DynamicPropertySource
    static void repositories(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", mysql::getJdbcUrl);
        registry.add("spring.datasource.username", mysql::getUsername);
        registry.add("spring.datasource.password", mysql::getPassword);
        registry.add("spring.datasource.driver-class-name", mysql::getDriverClassName);
        registry.add("spring.elasticsearch.uris",
                () -> "http://" + elasticsearch.getHost() + ":" + elasticsearch.getMappedPort(9200));
        registry.add("spring.data.mongodb.uri", () -> "mongodb://" + mongo.getHost() + ":"
                + mongo.getMappedPort(27017) + "/catalog_test?directConnection=true");
    }

    @Autowired org.flywaydb.core.Flyway flyway;
    @Autowired ProductService products;
    @Autowired ProductRepository database;
    @Autowired ProductSearchRepository index;
    @Autowired ProductMongoRepository documents;
    @Autowired ProductEventListener projections;
    @Autowired CatalogSearchService search;
    @Autowired OutboxEventRepository outbox;

    @AfterEach
    void resetContext() {
        TraceContext.clear();
        search.markEsHealthy(true);
    }

    @Test
    void contextLoads() {
        assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("5");
        assertThat(flyway.info().pending()).isEmpty();
        assertThat(index.count()).isNotNegative();
        assertThat(documents.count()).isNotNegative();
    }

    @Test
    void writesProductAndOutboxAndReadsBackBothProjections() {
        BigDecimal price = new BigDecimal("19.95");
        Product product = products.createProduct("CAT-01", "Canvas bag", "bags", "sample",
                price, "Canvas", "blue", "SPU-01", "{}");

        assertThat(products.findById(product.getId()).getSku()).isEqualTo("CAT-01");
        assertThat(outbox.findAll()).filteredOn(e -> "CAT-01".equals(e.getAggregateId()))
                .extracting(OutboxEvent::getEventType).containsExactly("catalog.product.created.v1");
        assertThat(index.findById(product.getId())).hasValueSatisfying(doc -> {
            assertThat(doc.getSku()).isEqualTo("CAT-01");
            assertThat(doc.getPrice()).isEqualByComparingTo(price);
        });
        assertThat(products.searchByCategory("bags")).extracting(ProductDocument::getId)
                .containsExactly(product.getId());
        assertThat(search.isEsHealthy()).isTrue();

        // The legacy create path writes ES directly. Exercise the Mongo projection explicitly.
        projections.syncToMongoDB(product);
        assertThat(documents.findBySku("CAT-01")).hasValueSatisfying(doc -> {
            assertThat(doc.getProductId()).isEqualTo(product.getId());
            assertThat(doc.getSpuId()).isEqualTo("SPU-01");
            assertThat(doc.getPrice()).isEqualByComparingTo(price);
        });
        products.deleteProduct(product.getId());
        assertThat(database.findById(product.getId())).isEmpty();
        assertThat(index.findById(product.getId())).isEmpty();
        assertThat(documents.findByProductId(product.getId())).isEmpty();
    }

    @Test
    void readsUnindexedProductFromDatabaseWhenSearchIsUnhealthy() {
        Product product = new Product();
        product.setSku("CAT-02");
        product.setName("Travel case");
        product.setCategory("cases");
        product.setBrand("travel");
        product.setPrice(new BigDecimal("42.50"));
        product.setStatus("ACTIVE");
        database.saveAndFlush(product);
        assertThat(index.findById(product.getId())).isEmpty();

        search.markEsHealthy(false);
        assertThat(products.searchByName("TRAVEL")).extracting(ProductDocument::getSku).containsExactly("CAT-02");
        assertThat(products.searchByBrand("travel")).extracting(ProductDocument::getId).containsExactly(product.getId());
        assertThat(products.searchByCategory("cases")).singleElement().satisfies(doc -> {
            assertThat(doc.getSku()).isEqualTo("CAT-02");
            assertThat(doc.getPrice()).isEqualByComparingTo("42.50");
        });
    }
}
