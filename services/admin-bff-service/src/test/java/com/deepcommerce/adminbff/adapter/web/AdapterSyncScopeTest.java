package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.adminbff.application.DataPermissionService;
import com.deepcommerce.adminbff.domain.adapter.OmsSyncRecord;
import com.deepcommerce.adminbff.domain.adapter.OmsSyncRecordRepository;
import com.deepcommerce.adminbff.domain.entity.OrderEntity;
import com.deepcommerce.adminbff.domain.entity.OrderRepository;
import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import com.deepcommerce.platform.trace.TraceContext;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.http.HttpStatus;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.*;

@Testcontainers
@DirtiesContext
@DataJpaTest(showSql = false, properties = {"spring.flyway.enabled=false", "spring.jpa.hibernate.ddl-auto=create-drop"})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ContextConfiguration(classes = AdapterSyncScopeTest.Config.class)
class AdapterSyncScopeTest {
    @Configuration
    @EntityScan(basePackageClasses = {OrderEntity.class, OmsSyncRecord.class})
    @EnableJpaRepositories(basePackageClasses = {OrderRepository.class, OmsSyncRecordRepository.class})
    static class Config {}

    @Container
    static final MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0");

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", mysql::getJdbcUrl);
        properties.add("spring.datasource.username", mysql::getUsername);
        properties.add("spring.datasource.password", mysql::getPassword);
        properties.add("spring.datasource.driver-class-name", mysql::getDriverClassName);
    }

    @Autowired OrderRepository orders;
    @Autowired OmsSyncRecordRepository sync;
    private AdapterProxyController controller;

    @BeforeEach
    void init() {
        var messages = new StaticMessageSource();
        messages.setUseCodeAsDefaultMessage(true);
        controller = new AdapterProxyController(messages, null, null, null, null, null, null, null,
                sync, null, orders, new DataPermissionService(), null, null, null);
        UserContext.set(UserContext.builder().userId("operator").channelScope(Set.of("WEB")).build());
        order("OTHER", "web");
        order("MINE", "WEB");
        order("NEXT", "WEB");
    }

    @AfterEach
    void clear() {
        UserContext.clear();
        TraceContext.clear();
    }

    private void order(String number, String channel) {
        var row = new OrderEntity();
        row.setOrderNo(number);
        row.setStatus("DRAFT");
        row.setChannel(channel);
        orders.save(row);
    }

    private OmsSyncRecord record(String vendor, String number) {
        var row = new OmsSyncRecord();
        row.setVendor(vendor);
        row.setOrderNo(number);
        row.setStatus("FAILED");
        row.setRetryCount(0);
        return sync.save(row);
    }

    @Test
    void scopeBeforeLimitAndTotals() {
        record("V", "MINE");
        record("V", "NEXT");
        record("v", "MINE");
        record("V", "mine");
        record("V", "UNBOUND");
        for (int i = 0; i < 21; i++) record("V", "OTHER");
        var page = controller.listSyncRecords("V", 0, 1).getData();
        assertThat(page.getTotal()).isEqualTo(2);
        assertThat(page.getHasNext()).isTrue();
        assertThat(page.getData()).extracting(r -> r.get("orderNo")).containsExactly("NEXT");
        var next = controller.listSyncRecords("V", 1, 1).getData();
        assertThat(next.getHasNext()).isFalse();
        assertThat(next.getData()).extracting(r -> r.get("orderNo")).containsExactly("MINE");
        assertThat(controller.syncSummary("V").getData()).containsEntry("failed", 2L).containsEntry("total", 2L);
    }

    @Test
    void reconciliationUsesOnlyVisibleOrdersBeforePaging() {
        record("v", "MINE").setStatus("SUCCESS");
        assertThat(controller.reconcile("V", 0, 1).getData()).extracting(r -> r.get("orderNo")).containsExactly("MINE");
        record("V", "NEXT").setStatus("SUCCESS");
        assertThat(controller.reconcile("V", 1, 1).getData()).isEmpty();
    }

    @Test
    void channelsAreExplicitAndCanBeRevokedOnTheSameThread() {
        record("V", "MINE");
        record("V", "OTHER");
        UserContext.set(UserContext.builder().userId("operator").channelScope(Set.of("WEB", "web")).build());
        assertThat(controller.listSyncRecords("V", 0, 10).getData().getTotal()).isEqualTo(2);
        assertThat(controller.syncSummary("V").getData()).containsEntry("total", 2L);
        UserContext.set(UserContext.builder().userId("operator").channelScope(Set.of()).build());
        assertThat(controller.listSyncRecords("V", 0, 10).getData().getTotal()).isZero();
        assertThat(controller.syncSummary("V").getData()).containsEntry("total", 0L);
        assertThat(controller.reconcile("V", 0, 10).getData()).isEmpty();
        missing(() -> controller.triggerSync("V", Map.of("orderNo", "MINE")));
    }

    @Test
    void manualCreationCannotAssertAnExternalOutcome() {
        assertThatThrownBy(() -> controller.createSyncRecord("V", Map.of("orderNo", "MINE", "status", "SUCCESS")))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
        assertThat(sync.count()).isZero();
        assertThat(controller.createSyncRecord("V", Map.of("orderNo", "MINE")).getData())
                .containsEntry("status", "PENDING").containsEntry("retryCount", 0);
        assertThat(controller.reconcile("V", 0, 1).getData()).extracting(r -> r.get("orderNo")).containsExactly("MINE");
    }

    @Test
    void anonymousReadsAreEmpty() {
        record("V", "MINE");
        UserContext.clear();
        assertThat(controller.listSyncRecords("V", 0, 10).getData().getTotal()).isZero();
        assertThat(controller.syncSummary("V").getData()).containsEntry("total", 0L);
        assertThat(controller.reconcile("V", 0, 10).getData()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"OTHER", "mine", "UNBOUND"})
    void deniedCommandsCannotChangeRecords(String number) {
        var row = record("V", number);
        Map<String, Object> body = Map.of("orderNo", number, "channel", "WEB");
        missing(() -> controller.createSyncRecord("V", body));
        missing(() -> controller.triggerSync("V", body));
        missing(() -> controller.retrySyncRecord("V", row.getId()));
        assertThat(row.getStatus()).isEqualTo("FAILED");
        assertThat(row.getRetryCount()).isZero();
        assertThat(sync.count()).isOne();
    }

    private void missing(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOfSatisfying(ResponseStatusException.class,
                ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    void visibleRetryAndTriggerRemainAvailable() {
        var row = record("V", "MINE");
        missing(() -> controller.retrySyncRecord("v", row.getId()));
        assertThat(controller.retrySyncRecord("V", row.getId()).getData())
                .containsEntry("status", "PENDING").containsEntry("retryCount", 1);
        assertThat(controller.triggerSync("V", Map.of("orderNo", "NEXT")).getData())
                .containsEntry("orderNo", "NEXT").containsEntry("status", "PENDING");
        assertThat(controller.syncSummary("V").getData()).containsEntry("pending", 2L);
    }
}
