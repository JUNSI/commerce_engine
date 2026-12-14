package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.adminbff.application.DataPermissionService;
import com.deepcommerce.adminbff.domain.entity.Customer;
import com.deepcommerce.adminbff.domain.entity.CustomerRepository;
import com.deepcommerce.adminbff.domain.entity.OrderEntity;
import com.deepcommerce.adminbff.domain.entity.OrderRepository;
import com.deepcommerce.adminbff.domain.entity.ProductRepository;
import com.deepcommerce.adminbff.domain.entity.Stock;
import com.deepcommerce.adminbff.domain.entity.StockRepository;
import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import com.deepcommerce.platform.trace.TraceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Set;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Exercises the legacy controller's row filters, not tenant ownership or HTTP authentication. */
@ExtendWith(MockitoExtension.class)
class AdminScopedReadTest {
    @Mock OrderRepository orders;
    @Mock CustomerRepository customers;
    @Mock StockRepository stocks;
    @Mock ProductRepository products;
    @Spy DataPermissionService permissions = new DataPermissionService();
    @InjectMocks AdminController controller;

    @BeforeEach
    void assignScope() {
        UserContext.set(UserContext.builder().userId("operator").roles(Set.of("ops"))
                .channelScope(Set.of("WEB")).storeScope(Set.of("store-a")).build());
    }

    @AfterEach
    void clear() {
        UserContext.clear();
        TraceContext.clear();
    }

    @Test
    void visibleOrdersAndRiskReviewArePagedAfterChannelFiltering() {
        var rows = List.of(order(1, "web"), order(2, null), order(3, "WEB"), order(4, "RETAIL"), order(5, "WEB"));
        when(orders.findAll()).thenReturn(rows);
        when(orders.findByStatusOrderByCreatedAtDesc("RISK_REVIEW")).thenReturn(rows);
        var first = controller.listOrders(0, 1, null, "match").getData();
        assertThat(first.getData()).extracting(AdminController.OrderDto::id).containsExactly(3L);
        assertThat(first.getTotal()).isEqualTo(2);
        assertThat(first.getHasNext()).isTrue();
        var last = controller.listRiskReviewOrders(1, 1).getData();
        assertThat(last.getData()).extracting(AdminController.OrderDto::id).containsExactly(5L);
        assertThat(last.getTotal()).isEqualTo(2);
        assertThat(last.getHasNext()).isFalse();
    }

    @Test
    void inventoryAndCustomersRejectForeignAndUnassignedStores() {
        when(stocks.findAll()).thenReturn(List.of(stock(1, null), stock(2, "store-b"), stock(3, "store-a")));
        when(customers.findAll()).thenReturn(List.of(customer(1, ""), customer(2, "store-b"), customer(3, "store-a")));
        var inventory = controller.listInventory(0, 1).getData();
        assertThat(inventory.getData()).extracting(AdminController.InventoryDto::id).containsExactly(3L);
        assertThat(inventory.getTotal()).isOne();
        var page = controller.listCustomers(0, 10, "match").getData();
        assertThat(page.getData()).extracting(AdminController.CustomerDto::id).containsExactly(3L);
        assertThat(page.getTotal()).isOne();
    }

    @Test
    void globalSearchLimitsEachSectionToFiveVisibleMatches() {
        when(orders.findAll()).thenReturn(LongStream.rangeClosed(1, 11)
                .mapToObj(id -> order(id, id <= 5 ? "RETAIL" : "WEB")).toList());
        when(customers.findAll()).thenReturn(LongStream.rangeClosed(1, 11)
                .mapToObj(id -> customer(id, id <= 5 ? "store-b" : "store-a")).toList());
        var result = controller.globalSearch("MATCH").getData();
        assertThat(result.get("orders")).extracting("id").containsExactly(6L, 7L, 8L, 9L, 10L);
        assertThat(result.get("customers")).extracting("id").containsExactly(6L, 7L, 8L, 9L, 10L);
    }

    @Test
    void missingPhoneDoesNotInterruptCustomerNumberSearch() {
        var row = customer(1, "store-a");
        row.setName("unrelated");
        row.setPhone(null);
        when(customers.findAll()).thenReturn(List.of(row));
        assertThat(controller.globalSearch("match").getData().get("customers")).extracting("id").containsExactly(1L);
    }

    @Test
    void groupRoleWithoutBusinessScopeDoesNotInheritPreviousSearchResults() {
        when(orders.findAll()).thenReturn(List.of(order(1, "WEB")));
        when(customers.findAll()).thenReturn(List.of(customer(1, "store-a")));
        var own = controller.globalSearch("match").getData();
        assertThat(own.get("orders")).hasSize(1);
        assertThat(own.get("customers")).hasSize(1);
        UserContext.set(UserContext.builder().userId("group").roles(Set.of("sys_admin"))
                .channelScope(Set.of()).storeScope(Set.of()).build());
        var empty = controller.globalSearch("match").getData();
        assertThat(empty.get("orders")).isEmpty();
        assertThat(empty.get("customers")).isEmpty();
    }

    @Test
    void emptyQueryDoesNotLoadAnyRecords() {
        controller.globalSearch(null).getData().values().forEach(rows -> assertThat(rows).isEmpty());
        verifyNoInteractions(orders, customers, products);
    }

    private static OrderEntity order(long id, String channel) {
        var row = new OrderEntity();
        row.setId(id);
        row.setOrderNo("match-" + id);
        row.setChannel(channel);
        row.setStatus("RISK_REVIEW");
        return row;
    }

    private static Customer customer(long id, String store) {
        var row = new Customer();
        row.setId(id);
        row.setCustomerNo("match-" + id);
        row.setName("match");
        row.setStoreCode(store);
        return row;
    }

    private static Stock stock(long id, String warehouse) {
        var row = new Stock();
        row.setId(id);
        row.setWarehouseCode(warehouse);
        return row;
    }
}
