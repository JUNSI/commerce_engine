package com.deepcommerce.adapterframework;

import com.deepcommerce.adapterframework.application.service.FieldMappingService;
import com.deepcommerce.adapterframework.domain.entity.FieldMapping;
import com.deepcommerce.adapterframework.reconciliation.application.service.ReconciliationService;
import com.deepcommerce.adapterframework.reconciliation.domain.entity.Discrepancy;
import com.deepcommerce.adapterframework.spi.AdapterRegistry;
import com.deepcommerce.adapterframework.spi.OmsAdapter;
import com.deepcommerce.adapterframework.spi.PayAdapter;
import com.deepcommerce.platform.AbstractIntegrationTest;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.springframework.data.domain.PageRequest;
import com.deepcommerce.platform.outbox.OutboxEventRepository;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@SpringBootTest
class AdapterFrameworkApplicationTests extends AbstractIntegrationTest {
    @Autowired Flyway flyway;
    @Autowired OutboxEventRepository events;
    @Autowired FieldMappingService mappings;

    @Test
    void contextLoads() {
        assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("5");
        assertThat(flyway.info().pending()).isEmpty();
        assertThat(events.count()).isZero();
    }

    @Test
    void persistsMappingsWithoutSeedingOrEnablingAnyVendor() {
        var mapping = new FieldMapping();
        mapping.setAdapterType("test");
        mapping.setVendor("fixture");
        mapping.setSourceField("source");
        mapping.setTargetField("target");
        var id = mappings.save(mapping).getId();
        assertThat(mappings.list("test", "fixture")).singleElement().satisfies(saved -> {
            assertThat(saved.getId()).isEqualTo(id);
            assertThat(saved.getTargetField()).isEqualTo("target");
            assertThat(saved.isActive()).isFalse();
        });
        assertThat(mappings.list("test", "other")).isEmpty();
        mappings.delete(id);
        assertThat(mappings.list(null, null)).isEmpty();
    }

    @Test
    void recordsReconciliationWithoutChangingOrderOrPaymentState(@Autowired ReconciliationService service) {
        var date = LocalDate.of(2026, 12, 19);
        var task = service.createTask("TEST", "fixture", date);
        assertThat(service.findTasksByVendor("fixture", "PENDING")).extracting("id").containsExactly(task.getId());
        assertThat(service.findTasksByVendor("other", "PENDING")).isEmpty();
        assertThat(service.executeTask(-1L, 0, 0, List.of())).isNull();
        var mismatch = new Discrepancy();
        mismatch.setBizNo("test-record");
        mismatch.setPlatformAmount(new BigDecimal("1234567890123456.78"));
        mismatch.setChannelAmount(new BigDecimal("1234567890123456.77"));
        service.executeTask(task.getId(), 2, 1, List.of(mismatch));

        var completed = service.findTaskById(task.getId());
        assertThat(completed.getStatus()).isEqualTo("COMPLETED");
        assertThat(completed.getDiscrepancyCount()).isOne();
        assertThat(completed.getMatchedRecords()).isOne();
        assertThat(completed.getBizDate()).isEqualTo(date);
        assertThat(service.listTasks(PageRequest.of(0, 10)).getTotalElements()).isEqualTo(1L);
        assertThat(service.listDiscrepanciesByTask(task.getId())).singleElement().satisfies(row -> {
            assertThat(row.getStatus()).isEqualTo("OPEN");
            assertThat(row.getPlatformAmount().subtract(row.getChannelAmount())).isEqualByComparingTo("0.01");
        });
        assertThat(service.listOpenDiscrepancies()).hasSize(1);
        service.resolveDiscrepancy(mismatch.getId(), "fixture checked");
        assertThat(service.listOpenDiscrepancies()).isEmpty();
        assertThat(service.listDiscrepanciesByTask(task.getId())).singleElement()
                .extracting(Discrepancy::getResolution).isEqualTo("fixture checked");
        assertThat(events.count()).isZero();
    }

    @Test
    void registryKeepsPaymentAndOmsLookupsSeparate(@Autowired AdapterRegistry applicationRegistry) {
        assertThat(applicationRegistry.listAll()).isEmpty();
        var registry = new AdapterRegistry();
        var oms = mock(OmsAdapter.class);
        var pay = mock(PayAdapter.class);
        when(oms.vendor()).thenReturn("warehouse");
        when(pay.provider()).thenReturn("processor");
        registry.registerOms(oms);
        registry.registerPay(pay);
        assertThat(registry.listOmsVendors()).containsExactly("warehouse");
        assertThat(registry.listPayProviders()).containsExactly("processor");
        assertThat(registry.getOms("warehouse")).isSameAs(oms);
        assertThat(registry.getPay("processor")).isSameAs(pay);
        assertThat(registry.getPay("warehouse")).isNull();
        assertThat(registry.getOms("processor")).isNull();
        registry.updateHealth("warehouse", "DOWN");
        assertThat(registry.getInfo("warehouse").getHealthStatus()).isEqualTo("DOWN");
        assertThat(registry.getInfo("processor").getHealthStatus()).isEqualTo("UP");
    }
}
