package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.domain.adapter.*;
import com.deepcommerce.adminbff.domain.approval.Approval;
import com.deepcommerce.adminbff.domain.approval.ApprovalRepository;
import com.deepcommerce.adminbff.domain.care.CareTicket;
import com.deepcommerce.adminbff.domain.care.CareTicketRepository;
import com.deepcommerce.adminbff.domain.config.*;
import com.deepcommerce.adminbff.domain.recon.ReconciliationRecord;
import com.deepcommerce.adminbff.domain.recon.ReconciliationRecordRepository;
import com.deepcommerce.adminbff.domain.entity.*;
import com.deepcommerce.adminbff.domain.work.WorkItem;
import com.deepcommerce.adminbff.domain.work.WorkItemRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class DataSeeder implements CommandLineRunner {

    private final FeatureFlagRepository featureFlagRepository;
    private final ConfigEntryRepository configEntryRepository;
    private final ReferentialRepository referentialRepository;
    private final ComplianceRuleRepository complianceRuleRepository;
    private final StoreRepository storeRepository;
    private final CampaignRepository campaignRepository;
    private final ProductRepository productRepository;
    private final CustomerRepository customerRepository;
    private final WorkItemRepository workItemRepository;
    private final ApprovalRepository approvalRepository;
    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final OrderStatusHistoryRepository orderStatusHistoryRepository;
    private final PaymentRepository paymentRepository;
    private final PaymentTransactionRepository paymentTransactionRepository;
    private final StockRepository stockRepository;
    private final ReservationRepository reservationRepository;
    private final CareTicketRepository careTicketRepository;
    private final ReconciliationRecordRepository reconciliationRecordRepository;
    private final SagaInstanceRepository sagaInstanceRepository;
    private final SagaStepLogRepository sagaStepLogRepository;
    private final AdapterRepository adapterRepository;
    private final FieldMappingRepository fieldMappingRepository;
    private final CallLogRepository callLogRepository;
    private final OmsSyncRecordRepository omsSyncRecordRepository;
    private final OmsSwitchHistoryRepository omsSwitchHistoryRepository;
    private final AdapterInterfaceRepository adapterInterfaceRepository;
    private final AdapterMetricRepository adapterMetricRepository;
    private final AdapterHealthCheckRepository adapterHealthCheckRepository;
    private final AdapterConfigHistoryRepository adapterConfigHistoryRepository;
    private final CrmSyncRecordRepository crmSyncRecordRepository;
    private final CrmSegmentRepository crmSegmentRepository;

    @Override
    @Transactional
    public void run(String... args) {
        boolean baseDataEmpty = featureFlagRepository.count() == 0;
        boolean orderDataEmpty = orderItemRepository.count() == 0;

        if (!baseDataEmpty && !orderDataEmpty) {
            log.info("Database already seeded, skipping");
            return;
        }

        log.info("Seeding initial admin data... baseDataEmpty={}, orderDataEmpty={}", baseDataEmpty, orderDataEmpty);

        if (baseDataEmpty) {
        // Feature Flags
        FeatureFlag ff1 = new FeatureFlag();
        ff1.setFlagKey("new-checkout-flow");
        ff1.setName("New Checkout Flow");
        ff1.setEnabled(true);
        ff1.setGrayScalePercent(10);
        ff1.setWhiteList("CUST001,CUST002");
        ff1.setDescription("Redesigned checkout experience");
        featureFlagRepository.save(ff1);

        FeatureFlag ff2 = new FeatureFlag();
        ff2.setFlagKey("express-delivery");
        ff2.setName("Express Delivery");
        ff2.setEnabled(false);
        ff2.setGrayScalePercent(0);
        ff2.setWhiteList("");
        ff2.setDescription("Same-day delivery option");
        featureFlagRepository.save(ff2);

        // Config Entries
        ConfigEntry ce1 = new ConfigEntry();
        ce1.setConfigKey("order.timeout.minutes");
        ce1.setConfigValue("30");
        ce1.setScope("GLOBAL");
        ce1.setDescription("Order auto-cancel timeout");
        ce1.setVersion(1);
        configEntryRepository.save(ce1);

        ConfigEntry ce2 = new ConfigEntry();
        ce2.setConfigKey("inventory.sync.interval");
        ce2.setConfigValue("300");
        ce2.setScope("CN");
        ce2.setDescription("Inventory sync interval seconds");
        ce2.setVersion(2);
        configEntryRepository.save(ce2);

        ConfigEntry ce3 = new ConfigEntry();
        ce3.setConfigKey("current.oms.vendor");
        ce3.setConfigValue("oms-baison");
        ce3.setScope("GLOBAL");
        ce3.setDescription("Current active OMS adapter vendor");
        ce3.setVersion(1);
        configEntryRepository.save(ce3);

        // Referentials
        String[][] refs = {
            {"COUNTRY", "CN", "China", "en", "1"},
            {"COUNTRY", "US", "United States", "en", "2"},
            {"ORDER_STATUS", "PENDING", "Pending", "en", "1"},
            {"ORDER_STATUS", "PAID", "Paid", "en", "2"},
        };
        for (String[] r : refs) {
            Referential ref = new Referential();
            ref.setCategory(r[0]);
            ref.setCode(r[1]);
            ref.setValue(r[2]);
            ref.setLocale(r[3]);
            ref.setSortOrder(Integer.parseInt(r[4]));
            ref.setActive(true);
            referentialRepository.save(ref);
        }

        // Compliance Rules
        ComplianceRule cr1 = new ComplianceRule();
        cr1.setRuleType("AGE_RESTRICTION");
        cr1.setName("Age Restriction Check");
        cr1.setConditionExpr("customer.age < 18");
        cr1.setAction("BLOCK");
        cr1.setActive(true);
        cr1.setGrayScale(false);
        complianceRuleRepository.save(cr1);

        ComplianceRule cr2 = new ComplianceRule();
        cr2.setRuleType("FRAUD_CHECK");
        cr2.setName("High Value Fraud Detection");
        cr2.setConditionExpr("order.amount > 50000 AND customer.tier == \"NEW\"");
        cr2.setAction("REVIEW");
        cr2.setActive(true);
        cr2.setGrayScale(true);
        complianceRuleRepository.save(cr2);

        // Stores
        Store s1 = new Store();
        s1.setBoutiqueCode("BJ001");
        s1.setSemCode("SEM_BJ_001");
        s1.setCrmCode("CRM_BJ_001");
        s1.setName("Beijing SKP");
        s1.setCountry("CN");
        s1.setCity("Beijing");
        s1.setAddress("No.1 SKP Rd");
        s1.setPickup(true);
        s1.setBsaod(true);
        s1.setServices("REPAIR,ALTERATION");
        s1.setAssortments("WATCH,BAG");
        s1.setGeoLat(39.9);
        s1.setGeoLng(116.4);
        s1.setLeadTime(2);
        s1.setActive(true);
        storeRepository.save(s1);

        Store s2 = new Store();
        s2.setBoutiqueCode("SH001");
        s2.setSemCode("SEM_SH_001");
        s2.setCrmCode("CRM_SH_001");
        s2.setName("Shanghai Plaza 66");
        s2.setCountry("CN");
        s2.setCity("Shanghai");
        s2.setAddress("No.66 Nanjing Rd");
        s2.setPickup(true);
        s2.setBsaod(false);
        s2.setServices("REPAIR");
        s2.setAssortments("WATCH,Jewelry");
        s2.setGeoLat(31.2);
        s2.setGeoLng(121.4);
        s2.setLeadTime(3);
        s2.setActive(true);
        storeRepository.save(s2);

        // Campaigns
        Campaign cam1 = new Campaign();
        cam1.setCode("SUMMER2024");
        cam1.setName("Summer Sale");
        cam1.setType("percentage");
        cam1.setValue(20);
        cam1.setStatus("ACTIVE");
        cam1.setStartAt("2024-06-01");
        cam1.setEndAt("2024-08-31");
        campaignRepository.save(cam1);

        Campaign cam2 = new Campaign();
        cam2.setCode("VIP10");
        cam2.setName("VIP Exclusive");
        cam2.setType("fixed");
        cam2.setValue(1000);
        cam2.setStatus("ACTIVE");
        cam2.setStartAt("2024-01-01");
        cam2.setEndAt("2024-12-31");
        campaignRepository.save(cam2);

        Campaign cam3 = new Campaign();
        cam3.setCode("NEWUSER");
        cam3.setName("New User Gift");
        cam3.setType("fixed");
        cam3.setValue(500);
        cam3.setStatus("EXPIRED");
        cam3.setStartAt("2024-01-01");
        cam3.setEndAt("2024-03-31");
        campaignRepository.save(cam3);

        // Products
        Product p1 = new Product();
        p1.setSku("SKU001");
        p1.setName("Luxury Watch A");
        p1.setCategory("Watches");
        p1.setPrice(29999);
        p1.setStatus("ACTIVE");
        productRepository.save(p1);

        Product p2 = new Product();
        p2.setSku("SKU002");
        p2.setName("Leather Bag B");
        p2.setCategory("Bags");
        p2.setPrice(15999);
        p2.setStatus("ACTIVE");
        productRepository.save(p2);

        Product p3 = new Product();
        p3.setSku("SKU003");
        p3.setName("Silk Scarf C");
        p3.setCategory("Accessories");
        p3.setPrice(3999);
        p3.setStatus("ACTIVE");
        productRepository.save(p3);

        Product p4 = new Product();
        p4.setSku("SKU004");
        p4.setName("Gold Ring D");
        p4.setCategory("Jewelry");
        p4.setPrice(8999);
        p4.setStatus("OUT_OF_STOCK");
        productRepository.save(p4);

        // Customers
        Customer c1 = new Customer();
        c1.setCustomerNo("CUST000001");
        c1.setName("Zhang ***");
        c1.setPhone("138****8888");
        c1.setEmail("z***@example.com");
        c1.setTier("VIP");
        c1.setStatus("ACTIVE");
        customerRepository.save(c1);

        Customer c2 = new Customer();
        c2.setCustomerNo("CUST000002");
        c2.setName("Li ***");
        c2.setPhone("139****9999");
        c2.setEmail("l***@example.com");
        c2.setTier("STANDARD");
        c2.setStatus("ACTIVE");
        customerRepository.save(c2);

        Customer c3 = new Customer();
        c3.setCustomerNo("CUST000003");
        c3.setName("Wang ***");
        c3.setPhone("137****7777");
        c3.setEmail("w***@example.com");
        c3.setTier("GOLD");
        c3.setStatus("ACTIVE");
        customerRepository.save(c3);

        Customer c4 = new Customer();
        c4.setCustomerNo("CUST000004");
        c4.setName("Chen ***");
        c4.setPhone("136****6666");
        c4.setEmail("c***@example.com");
        c4.setTier("STANDARD");
        c4.setStatus("INACTIVE");
        customerRepository.save(c4);

        // Work Items (Unified Operation Queue)
        WorkItem w1 = new WorkItem();
        w1.setWorkId("WK20241124001");
        w1.setResourceType("return");
        w1.setResourceId("RET20241120001");
        w1.setActionType("audit");
        w1.setSlaDeadline(LocalDateTime.now().minusMinutes(30));
        w1.setPriority("P0");
        w1.setStatus("pending");
        w1.setRequiredRoles("ops,ops_lead");
        w1.setTitle("审核退货 #RET20241120001");
        w1.setDescription("客户申请退货，原因：质量问题");
        workItemRepository.save(w1);

        WorkItem w2 = new WorkItem();
        w2.setWorkId("WK20241124002");
        w2.setResourceType("approval");
        w2.setResourceId("ADJ20241124001");
        w2.setActionType("approve");
        w2.setSlaDeadline(LocalDateTime.now().plusMinutes(45));
        w2.setPriority("P1");
        w2.setStatus("pending");
        w2.setRequiredRoles("ops_lead,fin");
        w2.setTitle("库存调整审批 #ADJ20241124001");
        w2.setDescription("仓库 WH01 库存差异调整 +50 SKU001");
        workItemRepository.save(w2);

        WorkItem w3 = new WorkItem();
        w3.setWorkId("WK20241124003");
        w3.setResourceType("order");
        w3.setResourceId("ORD20241120005");
        w3.setActionType("ecom-approve");
        w3.setSlaDeadline(LocalDateTime.now().plusHours(6));
        w3.setPriority("P2");
        w3.setStatus("pending");
        w3.setRequiredRoles("ecom_mgr");
        w3.setTitle("ECOM审批订单 #ORD20241120005");
        w3.setDescription("高价值订单需电商经理审批");
        workItemRepository.save(w3);

        WorkItem w4 = new WorkItem();
        w4.setWorkId("WK20241124004");
        w4.setResourceType("approval");
        w4.setResourceId("APR20241124002");
        w4.setActionType("approve");
        w4.setSlaDeadline(LocalDateTime.now().plusHours(48));
        w4.setPriority("P3");
        w4.setStatus("pending");
        w4.setRequiredRoles("fin");
        w4.setTitle("退款审批 #APR20241124002");
        w4.setDescription("订单 ORD20241119005 退款申请");
        workItemRepository.save(w4);

        WorkItem w5 = new WorkItem();
        w5.setWorkId("WK20241124005");
        w5.setResourceType("customer");
        w5.setResourceId("CUST000001");
        w5.setActionType("merge");
        w5.setSlaDeadline(LocalDateTime.now().plusDays(2));
        w5.setPriority("P3");
        w5.setStatus("claimed");
        w5.setAssignee("ops001");
        w5.setLockHolder("ops001");
        w5.setLockExpiredAt(LocalDateTime.now().plusMinutes(15));
        w5.setRequiredRoles("ops,ops_lead");
        w5.setTitle("客户合并 #CUST000001");
        w5.setDescription("重复客户档案合并处理");
        workItemRepository.save(w5);
        } // end baseDataEmpty

        if (orderDataEmpty) {
        // Orders (8 orders covering all statuses)
        seedOrder("ORD20241120001", "DRAFT", 1001L, new BigDecimal("2999.00"), "CNY", null,
                List.of(new ItemSeed("SKU001", "Luxury Watch A", 1, new BigDecimal("2999.00"))),
                List.of(new HistorySeed(null, "DRAFT", "system", "Order created")));

        seedOrder("ORD20241120002", "CONFIRMED", 1002L, new BigDecimal("5999.00"), "CNY", null,
                List.of(new ItemSeed("SKU002", "Leather Bag B", 1, new BigDecimal("5999.00"))),
                List.of(
                        new HistorySeed(null, "DRAFT", "system", "Order created"),
                        new HistorySeed("DRAFT", "CONFIRMED", "ops001", null)
                ));

        seedOrder("ORD20241120003", "PENDING_PAYMENT", 1003L, new BigDecimal("12999.00"), "CNY", null,
                List.of(new ItemSeed("SKU003", "Silk Scarf C", 2, new BigDecimal("6499.50"))),
                List.of(
                        new HistorySeed(null, "DRAFT", "system", "Order created"),
                        new HistorySeed("DRAFT", "CONFIRMED", "ops001", null),
                        new HistorySeed("CONFIRMED", "PENDING_PAYMENT", "system", "Awaiting payment")
                ));

        seedOrder("ORD20241120004", "PAID", 1004L, new BigDecimal("8999.00"), "CNY", null,
                List.of(new ItemSeed("SKU004", "Gold Ring D", 1, new BigDecimal("8999.00"))),
                List.of(
                        new HistorySeed(null, "DRAFT", "system", "Order created"),
                        new HistorySeed("DRAFT", "CONFIRMED", "ops001", null),
                        new HistorySeed("CONFIRMED", "PENDING_PAYMENT", "system", "Awaiting payment"),
                        new HistorySeed("PENDING_PAYMENT", "PAID", "system", "Payment received")
                ));

        seedOrder("ORD20241120005", "CANCELLED", 1005L, new BigDecimal("4999.00"), "CNY", "Customer requested",
                List.of(new ItemSeed("SKU005", "Diamond Necklace E", 1, new BigDecimal("4999.00"))),
                List.of(
                        new HistorySeed(null, "DRAFT", "system", "Order created"),
                        new HistorySeed("DRAFT", "CONFIRMED", "ops001", null),
                        new HistorySeed("CONFIRMED", "CANCELLED", "cs001", "Customer requested")
                ));

        seedOrder("ORD20241120006", "RISK_REVIEW", 1001L, new BigDecimal("159999.00"), "CNY", null,
                List.of(new ItemSeed("SKU001", "Luxury Watch A", 5, new BigDecimal("29999.00"))),
                List.of(
                        new HistorySeed(null, "DRAFT", "system", "Order created"),
                        new HistorySeed("DRAFT", "CONFIRMED", "ops001", null),
                        new HistorySeed("CONFIRMED", "RISK_REVIEW", "system", "High value order flagged")
                ));

        seedOrder("ORD20241120007", "SHIPPED", 1002L, new BigDecimal("3999.00"), "CNY", null,
                List.of(new ItemSeed("SKU003", "Silk Scarf C", 1, new BigDecimal("3999.00"))),
                List.of(
                        new HistorySeed(null, "DRAFT", "system", "Order created"),
                        new HistorySeed("DRAFT", "CONFIRMED", "ops001", null),
                        new HistorySeed("CONFIRMED", "PENDING_PAYMENT", "system", "Awaiting payment"),
                        new HistorySeed("PENDING_PAYMENT", "PAID", "system", "Payment received"),
                        new HistorySeed("PAID", "SHIPPED", "logi001", "Shipped via SF")
                ));

        seedOrder("ORD20241120008", "DELIVERED", 1003L, new BigDecimal("19999.00"), "CNY", null,
                List.of(
                        new ItemSeed("SKU001", "Luxury Watch A", 1, new BigDecimal("2999.00")),
                        new ItemSeed("SKU002", "Leather Bag B", 1, new BigDecimal("15999.00"))
                ),
                List.of(
                        new HistorySeed(null, "DRAFT", "system", "Order created"),
                        new HistorySeed("DRAFT", "CONFIRMED", "ops001", null),
                        new HistorySeed("CONFIRMED", "PENDING_PAYMENT", "system", "Awaiting payment"),
                        new HistorySeed("PENDING_PAYMENT", "PAID", "system", "Payment received"),
                        new HistorySeed("PAID", "SHIPPED", "logi001", "Shipped via SF"),
                        new HistorySeed("SHIPPED", "DELIVERED", "logi001", "Delivered to customer")
                ));
        } // end orderDataEmpty

        // Payments
        Payment pmt1 = new Payment();
        pmt1.setPaymentNo("PAY20241120001");
        pmt1.setOrderNo("ORD20241120001");
        pmt1.setAmount(new BigDecimal("2999.00"));
        pmt1.setCurrency("CNY");
        pmt1.setStatus("SUCCESS");
        pmt1.setPaymentMethod("WECHAT");
        pmt1.setPaidAt(LocalDateTime.of(2024, 11, 20, 10, 5));
        paymentRepository.save(pmt1);

        Payment pmt2 = new Payment();
        pmt2.setPaymentNo("PAY20241120002");
        pmt2.setOrderNo("ORD20241120002");
        pmt2.setAmount(new BigDecimal("5999.00"));
        pmt2.setCurrency("CNY");
        pmt2.setStatus("SUCCESS");
        pmt2.setPaymentMethod("ALIPAY");
        pmt2.setPaidAt(LocalDateTime.of(2024, 11, 20, 11, 10));
        paymentRepository.save(pmt2);

        Payment pmt3 = new Payment();
        pmt3.setPaymentNo("PAY20241120003");
        pmt3.setOrderNo("ORD20241120003");
        pmt3.setAmount(new BigDecimal("12999.00"));
        pmt3.setCurrency("CNY");
        pmt3.setStatus("SUCCESS");
        pmt3.setPaymentMethod("UNIONPAY");
        pmt3.setPaidAt(LocalDateTime.of(2024, 11, 19, 9, 30));
        paymentRepository.save(pmt3);

        Payment pmt4 = new Payment();
        pmt4.setPaymentNo("PAY20241120004");
        pmt4.setOrderNo("ORD20241120004");
        pmt4.setAmount(new BigDecimal("8999.00"));
        pmt4.setCurrency("CNY");
        pmt4.setStatus("CREATED");
        pmt4.setPaymentMethod("WECHAT");
        paymentRepository.save(pmt4);

        Payment pmt5 = new Payment();
        pmt5.setPaymentNo("PAY20241120005");
        pmt5.setOrderNo("ORD20241120005");
        pmt5.setAmount(new BigDecimal("4999.00"));
        pmt5.setCurrency("CNY");
        pmt5.setStatus("REFUNDED");
        pmt5.setPaymentMethod("ALIPAY");
        paymentRepository.save(pmt5);

        // Payment Transactions
        PaymentTransaction tx1 = new PaymentTransaction();
        tx1.setPaymentId(pmt1.getId());
        tx1.setTxNo("PAY20241120001-TX001");
        tx1.setType("CREATE");
        tx1.setStatus("SUCCESS");
        tx1.setAmount(new BigDecimal("2999.00"));
        tx1.setCurrency("CNY");
        tx1.setGatewayResponse("Payment created");
        paymentTransactionRepository.save(tx1);

        PaymentTransaction tx2 = new PaymentTransaction();
        tx2.setPaymentId(pmt1.getId());
        tx2.setTxNo("PAY20241120001-TX002");
        tx2.setType("INITIATE");
        tx2.setStatus("SUCCESS");
        tx2.setAmount(new BigDecimal("2999.00"));
        tx2.setCurrency("CNY");
        tx2.setGatewayResponse("WeChat pay redirect");
        paymentTransactionRepository.save(tx2);

        PaymentTransaction tx3 = new PaymentTransaction();
        tx3.setPaymentId(pmt1.getId());
        tx3.setTxNo("PAY20241120001-TX003");
        tx3.setType("CALLBACK");
        tx3.setStatus("SUCCESS");
        tx3.setAmount(new BigDecimal("2999.00"));
        tx3.setCurrency("CNY");
        tx3.setGatewayResponse("WeChat pay success");
        paymentTransactionRepository.save(tx3);

        PaymentTransaction tx4 = new PaymentTransaction();
        tx4.setPaymentId(pmt4.getId());
        tx4.setTxNo("PAY20241120004-TX001");
        tx4.setType("CREATE");
        tx4.setStatus("SUCCESS");
        tx4.setAmount(new BigDecimal("8999.00"));
        tx4.setCurrency("CNY");
        tx4.setGatewayResponse("Payment created");
        paymentTransactionRepository.save(tx4);

        PaymentTransaction tx5 = new PaymentTransaction();
        tx5.setPaymentId(pmt5.getId());
        tx5.setTxNo("PAY20241120005-TX001");
        tx5.setType("CREATE");
        tx5.setStatus("SUCCESS");
        tx5.setAmount(new BigDecimal("4999.00"));
        tx5.setCurrency("CNY");
        tx5.setGatewayResponse("Payment created");
        paymentTransactionRepository.save(tx5);

        PaymentTransaction tx6 = new PaymentTransaction();
        tx6.setPaymentId(pmt5.getId());
        tx6.setTxNo("PAY20241120005-TX004");
        tx6.setType("REFUND");
        tx6.setStatus("SUCCESS");
        tx6.setAmount(new BigDecimal("-4999.00"));
        tx6.setCurrency("CNY");
        tx6.setGatewayResponse("Customer refund");
        paymentTransactionRepository.save(tx6);

        // Stocks
        Stock st1 = new Stock();
        st1.setSku("SKU001");
        st1.setWarehouseCode("WH01");
        st1.setAvailableQty(150);
        st1.setReservedQty(20);
        st1.setLockedQty(30);
        stockRepository.save(st1);

        Stock st2 = new Stock();
        st2.setSku("SKU002");
        st2.setWarehouseCode("WH01");
        st2.setAvailableQty(80);
        st2.setReservedQty(10);
        st2.setLockedQty(15);
        stockRepository.save(st2);

        Stock st3 = new Stock();
        st3.setSku("SKU003");
        st3.setWarehouseCode("WH02");
        st3.setAvailableQty(5);
        st3.setReservedQty(2);
        st3.setLockedQty(8);
        stockRepository.save(st3);

        Stock st4 = new Stock();
        st4.setSku("SKU004");
        st4.setWarehouseCode("WH01");
        st4.setAvailableQty(0);
        st4.setReservedQty(0);
        st4.setLockedQty(50);
        stockRepository.save(st4);

        Stock st5 = new Stock();
        st5.setSku("SKU005");
        st5.setWarehouseCode("WH02");
        st5.setAvailableQty(200);
        st5.setReservedQty(50);
        st5.setLockedQty(100);
        stockRepository.save(st5);

        // Reservations
        Reservation res1 = new Reservation();
        res1.setReservationNo("RES20241120001");
        res1.setOrderNo("ORD20241120001");
        res1.setSku("SKU001");
        res1.setQuantity(1);
        res1.setStatus("RESERVED");
        res1.setWarehouseCode("WH01");
        reservationRepository.save(res1);

        Reservation res2 = new Reservation();
        res2.setReservationNo("RES20241120002");
        res2.setOrderNo("ORD20241120002");
        res2.setSku("SKU002");
        res2.setQuantity(1);
        res2.setStatus("CONFIRMED");
        res2.setWarehouseCode("WH01");
        reservationRepository.save(res2);

        Reservation res3 = new Reservation();
        res3.setReservationNo("RES20241120003");
        res3.setOrderNo("ORD20241120003");
        res3.setSku("SKU003");
        res3.setQuantity(2);
        res3.setStatus("RESERVED");
        res3.setWarehouseCode("WH02");
        reservationRepository.save(res3);

        Reservation res4 = new Reservation();
        res4.setReservationNo("RES20241120004");
        res4.setOrderNo("ORD20241120004");
        res4.setSku("SKU004");
        res4.setQuantity(1);
        res4.setStatus("RELEASED");
        res4.setWarehouseCode("WH01");
        reservationRepository.save(res4);

        // Approvals
        Approval a1 = new Approval();
        a1.setApprovalNo("APR20241120001");
        a1.setType("ORDER_CANCEL");
        a1.setTargetType("ORDER");
        a1.setTargetNo("ORD20241120001");
        a1.setRequester("sa001");
        a1.setApprover("manager001");
        a1.setStatus("PENDING");
        a1.setRequestedAt(LocalDateTime.of(2024, 11, 20, 10, 0));
        a1.setComment("Customer requested cancellation");
        approvalRepository.save(a1);

        Approval a2 = new Approval();
        a2.setApprovalNo("APR20241119002");
        a2.setType("REFUND");
        a2.setTargetType("ORDER");
        a2.setTargetNo("ORD20241119005");
        a2.setRequester("sa002");
        a2.setApprover("manager001");
        a2.setStatus("APPROVED");
        a2.setRequestedAt(LocalDateTime.of(2024, 11, 19, 14, 0));
        a2.setApprovedAt(LocalDateTime.of(2024, 11, 19, 14, 30));
        a2.setComment("Approved per policy");
        approvalRepository.save(a2);

        Approval a3 = new Approval();
        a3.setApprovalNo("APR20241118003");
        a3.setType("PRICE_OVERRIDE");
        a3.setTargetType("ORDER");
        a3.setTargetNo("ORD20241118002");
        a3.setRequester("sa001");
        a3.setApprover("manager002");
        a3.setStatus("REJECTED");
        a3.setRequestedAt(LocalDateTime.of(2024, 11, 18, 9, 0));
        a3.setApprovedAt(LocalDateTime.of(2024, 11, 18, 9, 15));
        a3.setComment("Exceeds discount limit");
        approvalRepository.save(a3);

        // Care Tickets
        CareTicket ct1 = new CareTicket();
        ct1.setTicketNo("TKT20241120001");
        ct1.setOrderNo("ORD20241120001");
        ct1.setCustomerId("CUST000001");
        ct1.setType("return");
        ct1.setStatus("Open");
        ct1.setPriority("P1");
        ct1.setSubject("退货申请");
        ct1.setDescription("客户申请退货，原因：商品与描述不符");
        ct1.setAssignedTo("cs001");
        ct1.setReturnReason("商品与描述不符");
        careTicketRepository.save(ct1);

        CareTicket ct2 = new CareTicket();
        ct2.setTicketNo("TKT20241119002");
        ct2.setOrderNo("ORD20241120002");
        ct2.setCustomerId("CUST000002");
        ct2.setType("exchange");
        ct2.setStatus("InProgress");
        ct2.setPriority("P0");
        ct2.setSubject("换货申请");
        ct2.setDescription("客户申请换货，尺码不合适");
        ct2.setAssignedTo("cs002");
        ct2.setReturnReason("尺码不合适");
        careTicketRepository.save(ct2);

        CareTicket ct3 = new CareTicket();
        ct3.setTicketNo("TKT20241118003");
        ct3.setOrderNo("ORD20241120003");
        ct3.setCustomerId("CUST000003");
        ct3.setType("repair");
        ct3.setStatus("Resolved");
        ct3.setPriority("P2");
        ct3.setSubject("维修申请");
        ct3.setDescription("手表走时不准，申请维修");
        ct3.setAssignedTo("cs001");
        careTicketRepository.save(ct3);

        // Reconciliation Records
        ReconciliationRecord rec1 = new ReconciliationRecord();
        rec1.setReconciliationNo("REC20241120001");
        rec1.setChannel("alipay");
        rec1.setAdapterVendor("pay-alipay");
        rec1.setOrderNo("ORD20241120001");
        rec1.setPaymentNo("PAY20241120001");
        rec1.setPlatformAmount(new BigDecimal("2999.00"));
        rec1.setChannelAmount(new BigDecimal("2999.00"));
        rec1.setDiffAmount(BigDecimal.ZERO);
        rec1.setStatus("MATCHED");
        reconciliationRecordRepository.save(rec1);

        ReconciliationRecord rec2 = new ReconciliationRecord();
        rec2.setReconciliationNo("REC20241120002");
        rec2.setChannel("wechat");
        rec2.setAdapterVendor("pay-wechat");
        rec2.setOrderNo("ORD20241120002");
        rec2.setPaymentNo("PAY20241120002");
        rec2.setPlatformAmount(new BigDecimal("5999.00"));
        rec2.setChannelAmount(new BigDecimal("5998.50"));
        rec2.setDiffAmount(new BigDecimal("-0.50"));
        rec2.setStatus("DISCREPANCY");
        reconciliationRecordRepository.save(rec2);

        ReconciliationRecord rec3 = new ReconciliationRecord();
        rec3.setReconciliationNo("REC20241120003");
        rec3.setChannel("unionpay");
        rec3.setAdapterVendor("pay-unionpay");
        rec3.setOrderNo("ORD20241120003");
        rec3.setPaymentNo("PAY20241120003");
        rec3.setPlatformAmount(new BigDecimal("12999.00"));
        rec3.setChannelAmount(new BigDecimal("12999.00"));
        rec3.setDiffAmount(BigDecimal.ZERO);
        rec3.setStatus("CLOSED");
        rec3.setClosedBy("fin001");
        rec3.setClosedAt(LocalDateTime.now());
        reconciliationRecordRepository.save(rec3);

        // Saga Instances & Step Logs (for visualization)
        if (sagaInstanceRepository.count() == 0) {
            // Saga 1: Completed order checkout
            SagaInstance s1 = seedSaga("ORDER_CHECKOUT", "Order Checkout Saga", "ORD20241120001", "COMPLETED", null, 5,
                    LocalDateTime.of(2024, 11, 20, 8, 0), LocalDateTime.of(2024, 11, 20, 8, 4), null);
            seedSagaStep(s1.getId(), 0, "RESERVE_INVENTORY", "ACTION", "SUCCESS", "SKU001 x2", "Reserved: SKU001 x2", null, LocalDateTime.of(2024, 11, 20, 8, 0), LocalDateTime.of(2024, 11, 20, 8, 0));
            seedSagaStep(s1.getId(), 1, "RISK_DETECTION", "ACTION", "SUCCESS", "orderNo=ORD20241120001, amount=15800", "Risk score: 12 (LOW)", null, LocalDateTime.of(2024, 11, 20, 8, 0), LocalDateTime.of(2024, 11, 20, 8, 1));
            seedSagaStep(s1.getId(), 2, "CREATE_PAYMENT", "ACTION", "SUCCESS", "channel=pay-alipay", "Payment PAY001 created", null, LocalDateTime.of(2024, 11, 20, 8, 1), LocalDateTime.of(2024, 11, 20, 8, 1));
            seedSagaStep(s1.getId(), 3, "INITIATE_PAYMENT", "ACTION", "SUCCESS", "gateway=alipay", "QR code generated", null, LocalDateTime.of(2024, 11, 20, 8, 1), LocalDateTime.of(2024, 11, 20, 8, 2));
            seedSagaStep(s1.getId(), 4, "WAIT_CALLBACK", "ACTION", "SUCCESS", "awaiting callback", "Payment confirmed by user", null, LocalDateTime.of(2024, 11, 20, 8, 2), LocalDateTime.of(2024, 11, 20, 8, 4));
            seedSagaStep(s1.getId(), 5, "NOTIFY_OMS", "ACTION", "SUCCESS", "oms=oms-baison", "Order pushed to OMS", null, LocalDateTime.of(2024, 11, 20, 8, 4), LocalDateTime.of(2024, 11, 20, 8, 4));

            // Saga 2: Running - stuck at payment callback
            SagaInstance s2 = seedSaga("ORDER_CHECKOUT", "Order Checkout Saga", "ORD20241120002", "RUNNING", "WAIT_CALLBACK", 4,
                    LocalDateTime.of(2024, 11, 26, 10, 30), null, null);
            seedSagaStep(s2.getId(), 0, "RESERVE_INVENTORY", "ACTION", "SUCCESS", "SKU002 x1", "Reserved: SKU002 x1", null, LocalDateTime.of(2024, 11, 26, 10, 30), LocalDateTime.of(2024, 11, 26, 10, 30));
            seedSagaStep(s2.getId(), 1, "RISK_DETECTION", "ACTION", "SUCCESS", "orderNo=ORD20241120002, amount=3200", "Risk score: 8 (LOW)", null, LocalDateTime.of(2024, 11, 26, 10, 30), LocalDateTime.of(2024, 11, 26, 10, 31));
            seedSagaStep(s2.getId(), 2, "CREATE_PAYMENT", "ACTION", "SUCCESS", "channel=pay-wechat", "Payment PAY002 created", null, LocalDateTime.of(2024, 11, 26, 10, 31), LocalDateTime.of(2024, 11, 26, 10, 31));
            seedSagaStep(s2.getId(), 3, "INITIATE_PAYMENT", "ACTION", "SUCCESS", "gateway=wechat", "PrepayId generated", null, LocalDateTime.of(2024, 11, 26, 10, 31), LocalDateTime.of(2024, 11, 26, 10, 32));
            seedSagaStep(s2.getId(), 4, "WAIT_CALLBACK", "ACTION", "PENDING", "awaiting callback", null, null, LocalDateTime.of(2024, 11, 26, 10, 32), null);

            // Saga 3: Paused for risk review
            SagaInstance s3 = seedSaga("ORDER_CHECKOUT", "Order Checkout Saga", "ORD20241120003", "PAUSED_REVIEW", "RISK_DETECTION", 1,
                    LocalDateTime.of(2024, 11, 26, 9, 15), null, null);
            seedSagaStep(s3.getId(), 0, "RESERVE_INVENTORY", "ACTION", "SUCCESS", "SKU003 x1", "Reserved: SKU003 x1", null, LocalDateTime.of(2024, 11, 26, 9, 15), LocalDateTime.of(2024, 11, 26, 9, 15));
            seedSagaStep(s3.getId(), 1, "RISK_DETECTION", "ACTION", "SUCCESS", "orderNo=ORD20241120003, amount=89000", "Risk score: 78 (HIGH) - triggered review", null, LocalDateTime.of(2024, 11, 26, 9, 15), LocalDateTime.of(2024, 11, 26, 9, 16));

            // Saga 4: Compensated (payment timeout)
            SagaInstance s4 = seedSaga("ORDER_CHECKOUT", "Order Checkout Saga", "ORD20241120004", "COMPENSATED", null, null,
                    LocalDateTime.of(2024, 11, 25, 16, 0), LocalDateTime.of(2024, 11, 25, 16, 5), "Payment callback timeout after 300s");
            seedSagaStep(s4.getId(), 0, "RESERVE_INVENTORY", "ACTION", "SUCCESS", "SKU001 x1", "Reserved: SKU001 x1", null, LocalDateTime.of(2024, 11, 25, 16, 0), LocalDateTime.of(2024, 11, 25, 16, 0));
            seedSagaStep(s4.getId(), 1, "RISK_DETECTION", "ACTION", "SUCCESS", "orderNo=ORD20241120004, amount=5600", "Risk score: 15 (LOW)", null, LocalDateTime.of(2024, 11, 25, 16, 0), LocalDateTime.of(2024, 11, 25, 16, 1));
            seedSagaStep(s4.getId(), 2, "CREATE_PAYMENT", "ACTION", "SUCCESS", "channel=pay-unionpay", "Payment PAY004 created", null, LocalDateTime.of(2024, 11, 25, 16, 1), LocalDateTime.of(2024, 11, 25, 16, 1));
            seedSagaStep(s4.getId(), 3, "INITIATE_PAYMENT", "ACTION", "SUCCESS", "gateway=unionpay", "TxnId generated", null, LocalDateTime.of(2024, 11, 25, 16, 1), LocalDateTime.of(2024, 11, 25, 16, 2));
            seedSagaStep(s4.getId(), 4, "WAIT_CALLBACK", "ACTION", "FAILED", "awaiting callback", null, "Callback timeout after 300s", LocalDateTime.of(2024, 11, 25, 16, 2), LocalDateTime.of(2024, 11, 25, 16, 7));
            seedSagaStep(s4.getId(), 5, "CANCEL_PAYMENT", "COMPENSATION", "SUCCESS", null, "Payment cancelled", null, LocalDateTime.of(2024, 11, 25, 16, 7), LocalDateTime.of(2024, 11, 25, 16, 8));
            seedSagaStep(s4.getId(), 6, "RELEASE_INVENTORY", "COMPENSATION", "SUCCESS", null, "Reservation released", null, LocalDateTime.of(2024, 11, 25, 16, 8), LocalDateTime.of(2024, 11, 25, 16, 8));

            // Saga 5: Failed - inventory insufficient
            SagaInstance s5 = seedSaga("ORDER_CHECKOUT", "Order Checkout Saga", "ORD20241120005", "FAILED", "RESERVE_INVENTORY", 0,
                    LocalDateTime.of(2024, 11, 25, 14, 20), LocalDateTime.of(2024, 11, 25, 14, 21), "Inventory insufficient for SKU005");
            seedSagaStep(s5.getId(), 0, "RESERVE_INVENTORY", "ACTION", "FAILED", "SKU005 x3", null, "Stock insufficient: requested 3, available 1", LocalDateTime.of(2024, 11, 25, 14, 20), LocalDateTime.of(2024, 11, 25, 14, 21));

            // Saga 6: Completed - refund saga
            SagaInstance s6 = seedSaga("ORDER_REFUND", "Order Refund Saga", "ORD20241120001", "COMPLETED", null, 3,
                    LocalDateTime.of(2024, 11, 25, 11, 0), LocalDateTime.of(2024, 11, 25, 11, 3), null);
            seedSagaStep(s6.getId(), 0, "VALIDATE_REFUND", "ACTION", "SUCCESS", "reason=Customer request", "Refund validated: ¥158.00", null, LocalDateTime.of(2024, 11, 25, 11, 0), LocalDateTime.of(2024, 11, 25, 11, 0));
            seedSagaStep(s6.getId(), 1, "REFUND_PAYMENT", "ACTION", "SUCCESS", "channel=pay-alipay", "Refund processed: RF001", null, LocalDateTime.of(2024, 11, 25, 11, 0), LocalDateTime.of(2024, 11, 25, 11, 2));
            seedSagaStep(s6.getId(), 2, "RESTORE_INVENTORY", "ACTION", "SUCCESS", "SKU001 x2", "Inventory restored", null, LocalDateTime.of(2024, 11, 25, 11, 2), LocalDateTime.of(2024, 11, 25, 11, 3));
            seedSagaStep(s6.getId(), 3, "NOTIFY_OMS", "ACTION", "SUCCESS", "oms=oms-baison", "Refund notified to OMS", null, LocalDateTime.of(2024, 11, 25, 11, 3), LocalDateTime.of(2024, 11, 25, 11, 3));

            // Saga 7: Running - return processing
            SagaInstance s7 = seedSaga("ORDER_RETURN", "Order Return Saga", "ORD20241120006", "RUNNING", "LOGISTICS_PICKUP", 2,
                    LocalDateTime.of(2024, 11, 24, 16, 0), null, null);
            seedSagaStep(s7.getId(), 0, "VALIDATE_RETURN", "ACTION", "SUCCESS", "reason=Quality issue", "Return validated", null, LocalDateTime.of(2024, 11, 24, 16, 0), LocalDateTime.of(2024, 11, 24, 16, 0));
            seedSagaStep(s7.getId(), 1, "CREATE_RETURN_ORDER", "ACTION", "SUCCESS", "oms=oms-wangdiantong", "Return order R001 created", null, LocalDateTime.of(2024, 11, 24, 16, 0), LocalDateTime.of(2024, 11, 24, 16, 1));
            seedSagaStep(s7.getId(), 2, "LOGISTICS_PICKUP", "ACTION", "PENDING", "carrier=logi-sf", "Awaiting SF pickup", null, LocalDateTime.of(2024, 11, 24, 16, 1), null);

            // Saga 8: Compensated - adapter unavailable
            SagaInstance s8 = seedSaga("ORDER_CHECKOUT", "Order Checkout Saga", "ORD20241120007", "COMPENSATED", null, null,
                    LocalDateTime.of(2024, 11, 24, 10, 0), LocalDateTime.of(2024, 11, 24, 10, 2), "oms-baison adapter returned 503");
            seedSagaStep(s8.getId(), 0, "RESERVE_INVENTORY", "ACTION", "SUCCESS", "SKU004 x1", "Reserved: SKU004 x1", null, LocalDateTime.of(2024, 11, 24, 10, 0), LocalDateTime.of(2024, 11, 24, 10, 0));
            seedSagaStep(s8.getId(), 1, "RISK_DETECTION", "ACTION", "SUCCESS", "orderNo=ORD20241120007, amount=1200", "Risk score: 5 (LOW)", null, LocalDateTime.of(2024, 11, 24, 10, 0), LocalDateTime.of(2024, 11, 24, 10, 0));
            seedSagaStep(s8.getId(), 2, "CREATE_PAYMENT", "ACTION", "SUCCESS", "channel=pay-alipay", "Payment PAY007 created", null, LocalDateTime.of(2024, 11, 24, 10, 0), LocalDateTime.of(2024, 11, 24, 10, 1));
            seedSagaStep(s8.getId(), 3, "INITIATE_PAYMENT", "ACTION", "SUCCESS", "gateway=alipay", "PrepayId generated", null, LocalDateTime.of(2024, 11, 24, 10, 1), LocalDateTime.of(2024, 11, 24, 10, 1));
            seedSagaStep(s8.getId(), 4, "WAIT_CALLBACK", "ACTION", "SUCCESS", "awaiting callback", "Payment confirmed", null, LocalDateTime.of(2024, 11, 24, 10, 1), LocalDateTime.of(2024, 11, 24, 10, 2));
            seedSagaStep(s8.getId(), 5, "NOTIFY_OMS", "ACTION", "FAILED", "oms=oms-baison", null, "oms-baison adapter returned HTTP 503", LocalDateTime.of(2024, 11, 24, 10, 2), LocalDateTime.of(2024, 11, 24, 10, 2));
            seedSagaStep(s8.getId(), 6, "REFUND_PAYMENT", "COMPENSATION", "SUCCESS", null, "Auto-refund processed", null, LocalDateTime.of(2024, 11, 24, 10, 2), LocalDateTime.of(2024, 11, 24, 10, 2));
        }

        // ========== IC: Adapters (per S-25 adapter list) ==========
        if (adapterRepository.count() == 0) {
            seedAdapter("oms-baison", "百胜 OMS", "OMS", "2.1.0", "handoff,cancel,return,status-normalizer", "REST", "https://oms.baison.api", 40, "UP", "百胜 OMS 适配器，支持订单下发、取消、退货", "https://oms.baison.api/v2", 5000, "3,exponential,1000", "API_KEY", "ak-****1234", true, "failureRateThreshold:50,waitDuration:30s", 200, 300, "履约集成组", "https://wiki/deepcommerce/adapters/oms-baison");
            seedAdapter("oms-wangdiantong", "旺店通 OMS", "OMS", "1.8.0", "handoff,cancel,return", "REST", "https://oms.wdt.api", 30, "UP", "旺店通 OMS 适配器", "https://oms.wdt.api/gateway", 8000, "3,fixed,2000", "API_KEY", "ak-****5678", true, "failureRateThreshold:50,waitDuration:30s", 150, 500, "履约集成组", "https://wiki/deepcommerce/adapters/oms-wdt");
            seedAdapter("oms-sap", "SAP OMS", "OMS", "3.0.0", "handoff,cancel,return,status-normalizer", "OData", "https://sap.odata.api", 20, "UP", "SAP OMS 适配器", "https://sap.odata.api/sap/opu/odata", 10000, "2,fixed,3000", "BASIC_AUTH", "usr-****9012", true, "failureRateThreshold:60,waitDuration:60s", 100, 800, "履约集成组", "https://wiki/deepcommerce/adapters/oms-sap");
            seedAdapter("oms-custom", "定制 OMS", "OMS", "1.0.0", "handoff,cancel", "REST", "https://oms.custom.api", 10, "DEGRADED", "定制 OMS 适配器", "https://oms.custom.api/v1", 6000, "3,exponential,1500", "API_KEY", "ak-****3456", true, "failureRateThreshold:50,waitDuration:30s", 50, 400, "履约集成组", "https://wiki/deepcommerce/adapters/oms-custom");
            seedAdapter("oms-baozun", "宝尊 OMS", "OMS", "2.0.0", "handoff,cancel,return", "REST", "https://oms.baozun.api", 0, "DISABLED", "宝尊 OMS 适配器（规划中）", "https://oms.baozun.api/v2", 5000, "3,exponential,1000", "OAUTH2", "oauth-****7890", false, "failureRateThreshold:50,waitDuration:30s", 100, 300, "履约集成组", "https://wiki/deepcommerce/adapters/oms-baozun");
            seedAdapter("pay-alipay", "支付宝", "PAY", "4.0.0", "initiate,confirm,callback,refund,qrcode", "REST", "https://openapi.alipay.com", 50, "UP", "支付宝支付渠道", "https://openapi.alipay.com/gateway.do", 5000, "3,exponential,1000", "RSA2", "appid-****1111", true, "failureRateThreshold:50,waitDuration:30s", 500, 200, "支付集成组", "https://wiki/deepcommerce/adapters/pay-alipay");
            seedAdapter("pay-wechat", "微信支付", "PAY", "3.2.0", "initiate,confirm,callback,refund,qrcode", "REST", "https://api.mch.weixin.qq.com", 40, "UP", "微信支付渠道", "https://api.mch.weixin.qq.com/v3", 5000, "3,exponential,1000", "RSA", "mchid-****2222", true, "failureRateThreshold:50,waitDuration:30s", 400, 250, "支付集成组", "https://wiki/deepcommerce/adapters/pay-wechat");
            seedAdapter("pay-unionpay", "银联支付", "PAY", "2.1.0", "initiate,confirm,callback,refund", "REST", "https://gateway.95516.com", 10, "UP", "银联支付渠道", "https://gateway.95516.com/api", 8000, "3,fixed,2000", "CERT", "cert-****3333", true, "failureRateThreshold:50,waitDuration:30s", 100, 500, "支付集成组", "https://wiki/deepcommerce/adapters/pay-unionpay");
            seedAdapter("pay-cod", "货到付款", "PAY", "1.0.0", "confirm-by-store", "REST", "internal://cod", 0, "UP", "门店货到付款", "internal://cod/confirm", 2000, "1,fixed,500", "NONE", "n/a", false, "", 50, 100, "门店运营组", "https://wiki/deepcommerce/adapters/pay-cod");
            seedAdapter("logi-sf", "顺丰物流", "LOGI", "2.0.0", "waybill,tracking,pickup,address-check,timeslots", "REST", "https://api.sf-express.com", 60, "UP", "顺丰物流适配器", "https://api.sf-express.com/route-api", 5000, "3,exponential,1000", "API_KEY", "ak-****4444", true, "failureRateThreshold:50,waitDuration:30s", 300, 300, "物流集成组", "https://wiki/deepcommerce/adapters/logi-sf");
            seedAdapter("logi-xforce", "XForce 物流", "LOGI", "1.5.0", "waybill,tracking,pickup", "REST", "https://api.xforce.com", 40, "UP", "XForce 物流适配器", "https://api.xforce.com/logistics", 6000, "3,fixed,1500", "API_KEY", "ak-****5555", true, "failureRateThreshold:50,waitDuration:30s", 200, 400, "物流集成组", "https://wiki/deepcommerce/adapters/logi-xforce");
            seedAdapter("sap-po", "SAP PO", "SAP", "3.0.0", "OData,SOAP,IDoc,REST", "OData", "https://sap.po.api", 100, "UP", "SAP 主数据/财务集成", "https://sap.po.api/sap/bc", 15000, "2,fixed,5000", "BASIC_AUTH", "usr-****6666", true, "failureRateThreshold:60,waitDuration:60s", 50, 1000, "财务集成组", "https://wiki/deepcommerce/adapters/sap-po");
            seedAdapter("tmall", "天猫 BQ Hub", "CHANNEL", "1.0.0", "order-sync,inventory-sync,refund-sync", "REST", "https://bq.tmall.api", 0, "DISABLED", "天猫渠道集成（P4）", "https://bq.tmall.api/router", 5000, "3,exponential,1000", "OAUTH2", "oauth-****7777", false, "failureRateThreshold:50,waitDuration:30s", 100, 300, "渠道集成组", "https://wiki/deepcommerce/adapters/tmall");
            seedAdapter("fapiao-xforce", "XForce 发票", "CAPABILITY", "1.2.0", "apply,callback,download", "REST", "https://fapiao.xforce.api", 100, "UP", "电子发票适配器", "https://fapiao.xforce.api/invoice", 4000, "3,exponential,1000", "API_KEY", "ak-****8888", true, "failureRateThreshold:50,waitDuration:30s", 200, 250, "财务集成组", "https://wiki/deepcommerce/adapters/fapiao-xforce");
            seedAdapter("addr-tencent", "腾讯地址", "CAPABILITY", "1.0.0", "address-check", "REST", "https://lbs.qq.com", 100, "UP", "地址校验服务", "https://lbs.qq.com/ws/geocoder/v1", 3000, "3,exponential,500", "API_KEY", "ak-****9999", false, "", 500, 100, "基础服务组", "https://wiki/deepcommerce/adapters/addr-tencent");
            seedAdapter("crm-webpower", "WebPower CRM", "CRM", "2.0.0", "crm-sync", "REST", "https://api.webpower.com", 100, "UP", "CRM 同步服务", "https://api.webpower.com/v2", 5000, "3,exponential,1000", "API_KEY", "ak-****0000", true, "failureRateThreshold:50,waitDuration:30s", 100, 300, "营销集成组", "https://wiki/deepcommerce/adapters/crm-webpower");
        }

        // ========== IC: Field Mappings ==========
        if (fieldMappingRepository.count() == 0) {
            seedFieldMapping("OMS", "oms-baison", "orderNo", "order_number", "UPPERCASE", 1);
            seedFieldMapping("OMS", "oms-baison", "status", "order_status", "MAP:{DRAFT:1,PENDING:2,CONFIRMED:3}", 2);
            seedFieldMapping("OMS", "oms-baison", "totalAmount", "total_amount", "MULTIPLY:100", 3);
            seedFieldMapping("OMS", "oms-wangdiantong", "orderNo", "trade_no", "", 1);
            seedFieldMapping("OMS", "oms-wangdiantong", "status", "trade_status", "MAP:{DRAFT:0,PENDING:1,CONFIRMED:2}", 2);
            seedFieldMapping("PAY", "pay-alipay", "tradeNo", "out_trade_no", "", 1);
            seedFieldMapping("PAY", "pay-alipay", "amount", "total_amount", "DIVIDE:100", 2);
            seedFieldMapping("PAY", "pay-wechat", "tradeNo", "out_trade_no", "", 1);
            seedFieldMapping("PAY", "pay-wechat", "amount", "total_fee", "", 2);
            seedFieldMapping("LOGI", "logi-sf", "trackingNo", "waybillNo", "", 1);
            seedFieldMapping("LOGI", "logi-sf", "recipientPhone", "tel", "MASK:3,4", 2);
            seedFieldMapping("SAP", "sap-po", "sku", "materialNo", "PREFIX:MAT-", 1);
            seedFieldMapping("SAP", "sap-po", "storeCode", "plant", "", 2);
            // CRM field mappings: CE standard -> WebPower CRM
            seedFieldMapping("CRM", "crm-webpower", "customerId", "contact_id", "", 1);
            seedFieldMapping("CRM", "crm-webpower", "name", "full_name", "", 2);
            seedFieldMapping("CRM", "crm-webpower", "email", "email_address", "LOWERCASE", 3);
            seedFieldMapping("CRM", "crm-webpower", "phone", "mobile_number", "", 4);
            seedFieldMapping("CRM", "crm-webpower", "gender", "sex", "MAP:{MALE:M,FEMALE:F,UNKNOWN:U}", 5);
            seedFieldMapping("CRM", "crm-webpower", "birthDate", "date_of_birth", "DATE_FORMAT", 6);
            seedFieldMapping("CRM", "crm-webpower", "vipLevel", "member_tier", "PREFIX:VIP-", 7);
            seedFieldMapping("CRM", "crm-webpower", "totalSpend", "lifetime_value", "MULTIPLY:100", 8);
            seedFieldMapping("CRM", "crm-webpower", "city", "location_city", "", 9);
            seedFieldMapping("CRM", "crm-webpower", "registrationDate", "created_at", "DATE_FORMAT", 10);
        }

        // ========== IC: Call Logs ==========
        if (callLogRepository.count() == 0) {
            seedCallLog("oms-baison", "OMS", "POST /orders/handoff", "REQ-001", "SUCCESS", 245, "{orderNo:ORD001}", "{code:200}", "");
            seedCallLog("oms-baison", "OMS", "POST /orders/cancel", "REQ-002", "SUCCESS", 180, "{orderNo:ORD002}", "{code:200}", "");
            seedCallLog("pay-alipay", "PAY", "POST /trade/precreate", "REQ-003", "SUCCESS", 320, "{out_trade_no:ORD001}", "{qr_code:xxx}", "");
            seedCallLog("pay-wechat", "PAY", "POST /pay/unifiedorder", "REQ-004", "SUCCESS", 280, "{out_trade_no:ORD002}", "{code_url:xxx}", "");
            seedCallLog("logi-sf", "LOGI", "POST /route/query", "REQ-005", "SUCCESS", 150, "{waybillNo:SF001}", "{routes:[]}", "");
            seedCallLog("oms-wangdiantong", "OMS", "POST /trade/query", "REQ-006", "FAILED", 5000, "{trade_no:ORD003}", "", "Connection timeout after 5000ms");
            seedCallLog("sap-po", "SAP", "GET /sap/opu/odata/sap/Z_SALES_ORDER", "REQ-007", "SUCCESS", 420, "{materialNo:MAT-SKU001}", "{d:results:[]}", "");
            seedCallLog("pay-unionpay", "PAY", "POST /gateway/api/webTransReq.do", "REQ-008", "SUCCESS", 380, "{orderId:ORD004}", "{respCode:00}", "");
            seedCallLog("fapiao-xforce", "CAPABILITY", "POST /invoice/apply", "REQ-009", "SUCCESS", 210, "{orderNo:ORD001}", "{invoiceNo:FP001}", "");
            seedCallLog("addr-tencent", "CAPABILITY", "GET /ws/geocoder/v1", "REQ-010", "SUCCESS", 95, "{address:北京}", "{location:{lat:39.9,lng:116.4}}", "");
            // CRM call logs
            seedCallLog("crm-webpower", "CRM", "POST /rest/contacts/CUST001", "REQ-011", "SUCCESS", 180, "{contact_id:CUST001,full_name:Alice}", "{id:WP001,status:updated}", "");
            seedCallLog("crm-webpower", "CRM", "POST /rest/contacts/CUST002", "REQ-012", "SUCCESS", 165, "{contact_id:CUST002,full_name:Bob}", "{id:WP002,status:created}", "");
            seedCallLog("crm-webpower", "CRM", "POST /rest/contacts/CUST003/tags", "REQ-013", "SUCCESS", 120, "{tags:[VIP,HighValue]}", "{tags_added:2}", "");
            seedCallLog("crm-webpower", "CRM", "POST /rest/campaigns/CAMP001/send", "REQ-014", "SUCCESS", 240, "{recipients:[CUST001,CUST002]}", "{sent:2,failed:0}", "");
            seedCallLog("crm-webpower", "CRM", "POST /rest/events", "REQ-015", "SUCCESS", 90, "{customerId:CUST001,eventType:ORDER_COMPLETED}", "{tracked:true}", "");
            seedCallLog("crm-webpower", "CRM", "POST /rest/contacts/CUST004", "REQ-016", "FAILED", 5000, "{contact_id:CUST004}", "", "HTTP 429, Rate limit exceeded");
        }

        // ========== IC: Adapter Interface Contracts ==========
        if (adapterInterfaceRepository.count() == 0) {
            seedAdapterInterface("oms-baison", "handoff", "订单下发", "POST", "/orders/handoff", "将订单下发到 OMS 仓库");
            seedAdapterInterface("oms-baison", "cancel", "订单取消", "POST", "/orders/cancel", "取消已下发的订单");
            seedAdapterInterface("oms-baison", "queryStatus", "订单状态查询", "GET", "/orders/{orderNo}/status", "查询订单履约状态");
            seedAdapterInterface("oms-baison", "returnOrder", "退货入库", "POST", "/orders/return", "处理退货入库申请");
            seedAdapterInterface("pay-alipay", "precreate", "扫码预下单", "POST", "/trade/precreate", "生成支付宝支付二维码");
            seedAdapterInterface("pay-alipay", "query", "交易查询", "GET", "/trade/query", "查询支付宝交易状态");
            seedAdapterInterface("pay-alipay", "refund", "退款", "POST", "/trade/refund", "发起支付宝退款");
            seedAdapterInterface("pay-wechat", "unifiedorder", "统一下单", "POST", "/pay/unifiedorder", "微信支付统一下单");
            seedAdapterInterface("pay-wechat", "refund", "退款", "POST", "/secapi/pay/refund", "微信支付退款");
            seedAdapterInterface("logi-sf", "createWaybill", "创建运单", "POST", "/route/express/order", "创建顺丰运单");
            seedAdapterInterface("logi-sf", "queryTracking", "轨迹查询", "GET", "/route/query", "查询物流轨迹");
            seedAdapterInterface("sap-po", "salesOrder", "销售订单", "GET", "/sap/opu/odata/sap/Z_SALES_ORDER", "查询 SAP 销售订单");
            seedAdapterInterface("sap-po", "materialMaster", "物料主数据", "GET", "/sap/opu/odata/sap/Z_MATERIAL", "查询物料主数据");
            seedAdapterInterface("fapiao-xforce", "apply", "发票申请", "POST", "/invoice/apply", "申请电子发票");
            seedAdapterInterface("fapiao-xforce", "download", "发票下载", "GET", "/invoice/download", "下载电子发票 PDF");
            seedAdapterInterface("addr-tencent", "geocoder", "地址解析", "GET", "/ws/geocoder/v1", "将地址解析为经纬度");
            // CRM interface contracts
            seedAdapterInterface("crm-webpower", "syncContact", "联系人同步", "POST", "/rest/contacts/{customerId}", "创建或更新 CRM 联系人");
            seedAdapterInterface("crm-webpower", "queryContact", "联系人查询", "GET", "/rest/contacts/{customerId}", "查询 CRM 联系人详情");
            seedAdapterInterface("crm-webpower", "deleteContact", "联系人删除", "DELETE", "/rest/contacts/{customerId}", "删除 CRM 联系人");
            seedAdapterInterface("crm-webpower", "addTags", "添加标签", "POST", "/rest/contacts/{customerId}/tags", "为联系人添加标签");
            seedAdapterInterface("crm-webpower", "removeTags", "移除标签", "POST", "/rest/contacts/{customerId}/tags/remove", "为联系人移除标签");
            seedAdapterInterface("crm-webpower", "queryTags", "查询标签", "GET", "/rest/contacts/{customerId}/tags", "查询联系人标签");
            seedAdapterInterface("crm-webpower", "sendCampaign", "发送营销活动", "POST", "/rest/campaigns/{campaignId}/send", "触发营销活动发送");
            seedAdapterInterface("crm-webpower", "trackEvent", "事件追踪", "POST", "/rest/events", "上报客户行为事件");
        }

        // ========== IC: Adapter Runtime Metrics (last 6 hours) ==========
        if (adapterMetricRepository.count() == 0) {
            LocalDateTime now = LocalDateTime.now();
            for (int i = 5; i >= 0; i--) {
                LocalDateTime start = now.minusHours(i).withMinute(0).withSecond(0).withNano(0);
                LocalDateTime end = start.plusHours(1);
                seedAdapterMetric("oms-baison", start, end, 1200, 1188, 12, new BigDecimal("99.00"), 180, 450, 20);
                seedAdapterMetric("pay-alipay", start, end, 3500, 3493, 7, new BigDecimal("99.80"), 220, 380, 58);
                seedAdapterMetric("pay-wechat", start, end, 2800, 2786, 14, new BigDecimal("99.50"), 195, 340, 47);
                seedAdapterMetric("logi-sf", start, end, 800, 792, 8, new BigDecimal("99.00"), 140, 280, 13);
                seedAdapterMetric("sap-po", start, end, 150, 144, 6, new BigDecimal("96.00"), 520, 1200, 3);
            }
            // DEGRADED adapter: lower success rate
            for (int i = 5; i >= 0; i--) {
                LocalDateTime start = now.minusHours(i).withMinute(0).withSecond(0).withNano(0);
                LocalDateTime end = start.plusHours(1);
                seedAdapterMetric("oms-custom", start, end, 200, 170, 30, new BigDecimal("85.00"), 350, 800, 3);
            }
            // CRM adapter metrics
            for (int i = 5; i >= 0; i--) {
                LocalDateTime start = now.minusHours(i).withMinute(0).withSecond(0).withNano(0);
                LocalDateTime end = start.plusHours(1);
                seedAdapterMetric("crm-webpower", start, end, 600, 594, 6, new BigDecimal("99.00"), 150, 280, 10);
            }
        }

        // ========== IC: Adapter Health Check History ==========
        if (adapterHealthCheckRepository.count() == 0) {
            seedAdapterHealth("oms-baison", "HTTP", "https://oms.baison.api/v2/health", "PASS", "HTTP 200, RT 45ms", 45);
            seedAdapterHealth("oms-baison", "HTTP", "https://oms.baison.api/v2/health", "PASS", "HTTP 200, RT 52ms", 52);
            seedAdapterHealth("oms-baison", "HTTP", "https://oms.baison.api/v2/health", "PASS", "HTTP 200, RT 38ms", 38);
            seedAdapterHealth("pay-alipay", "HTTP", "https://openapi.alipay.com/gateway.do", "PASS", "HTTP 200, RT 28ms", 28);
            seedAdapterHealth("pay-alipay", "HTTP", "https://openapi.alipay.com/gateway.do", "PASS", "HTTP 200, RT 31ms", 31);
            seedAdapterHealth("pay-wechat", "HTTP", "https://api.mch.weixin.qq.com/v3/health", "PASS", "HTTP 200, RT 35ms", 35);
            seedAdapterHealth("logi-sf", "HTTP", "https://api.sf-express.com/route-api/health", "PASS", "HTTP 200, RT 22ms", 22);
            seedAdapterHealth("sap-po", "HTTP", "https://sap.po.api/sap/bc/ping", "PASS", "HTTP 200, RT 180ms", 180);
            seedAdapterHealth("sap-po", "HTTP", "https://sap.po.api/sap/bc/ping", "PASS", "HTTP 200, RT 210ms", 210);
            seedAdapterHealth("oms-custom", "HTTP", "https://oms.custom.api/v1/health", "FAIL", "HTTP 503, Service Unavailable", 6000);
            seedAdapterHealth("oms-custom", "HTTP", "https://oms.custom.api/v1/health", "FAIL", "HTTP 504, Gateway Timeout", 8000);
            seedAdapterHealth("oms-custom", "HTTP", "https://oms.custom.api/v1/health", "PASS", "HTTP 200, RT 420ms", 420);
            // CRM health checks
            seedAdapterHealth("crm-webpower", "HTTP", "https://api.webpower.com/v2/health", "PASS", "HTTP 200, RT 55ms", 55);
            seedAdapterHealth("crm-webpower", "HTTP", "https://api.webpower.com/v2/health", "PASS", "HTTP 200, RT 48ms", 48);
            seedAdapterHealth("crm-webpower", "HTTP", "https://api.webpower.com/v2/health", "PASS", "HTTP 200, RT 62ms", 62);
        }

        // ========== IC: Adapter Config Change History ==========
        if (adapterConfigHistoryRepository.count() == 0) {
            seedAdapterConfigHistory("oms-baison", "weight", "30", "40", "admin001");
            seedAdapterConfigHistory("oms-baison", "timeoutMs", "3000", "5000", "admin001");
            seedAdapterConfigHistory("pay-alipay", "rateLimitQps", "300", "500", "admin002");
            seedAdapterConfigHistory("pay-wechat", "rateLimitQps", "250", "400", "admin002");
            seedAdapterConfigHistory("logi-sf", "circuitBreakerEnabled", "false", "true", "admin003");
            seedAdapterConfigHistory("sap-po", "timeoutMs", "10000", "15000", "admin004");
            seedAdapterConfigHistory("oms-custom", "healthStatus", "UP", "DEGRADED", "system");
        }

        // ========== IC: OMS Sync Records ==========
        if (omsSyncRecordRepository.count() == 0) {
            seedOmsSyncRecord("oms-baison", "ORD-20241120001", "ORDER_PUSH", "SUCCESS", null, 0);
            seedOmsSyncRecord("oms-baison", "ORD-20241120002", "ORDER_PUSH", "SUCCESS", null, 0);
            seedOmsSyncRecord("oms-baison", "ORD-20241120003", "ORDER_PUSH", "FAILED", "HTTP 503, OMS service unavailable", 2);
            seedOmsSyncRecord("oms-baison", "ORD-20241120004", "ORDER_PUSH", "SUCCESS", null, 0);
            seedOmsSyncRecord("oms-baison", "ORD-20241120005", "ORDER_PUSH", "PENDING", null, 0);
            seedOmsSyncRecord("oms-baison", "ORD-20241120006", "ORDER_PUSH", "SYNCING", null, 0);
            seedOmsSyncRecord("oms-baison", "ORD-20241120007", "ORDER_PUSH", "RETRYING", "Connection timeout, retry 1/3", 1);
            seedOmsSyncRecord("oms-baison", "ORD-20241120008", "INVENTORY_SYNC", "SUCCESS", null, 0);
            seedOmsSyncRecord("oms-baison", "ORD-20241120009", "STATUS_PULL", "SUCCESS", null, 0);
            seedOmsSyncRecord("oms-wangdiantong", "ORD-20241120010", "ORDER_PUSH", "SUCCESS", null, 0);
            seedOmsSyncRecord("oms-wangdiantong", "ORD-20241120011", "ORDER_PUSH", "SUCCESS", null, 0);
        }

        // ========== IC: OMS Switch History ==========
        if (omsSwitchHistoryRepository.count() == 0) {
            seedOmsSwitchHistory("oms-wangdiantong", "oms-baison", "Baison OMS offers better SLA and lower latency", "admin001");
            seedOmsSwitchHistory("oms-baison", "oms-sap", "Temporary switch for SAP PO integration testing", "admin002");
            seedOmsSwitchHistory("oms-sap", "oms-baison", "Testing complete, revert to production OMS", "admin002");
        }

        // ========== CRM: Sync Records ==========
        if (crmSyncRecordRepository.count() == 0) {
            seedCrmSyncRecord("crm-webpower", "CUST001", "CONTACT_SYNC", "CE_TO_CRM", "SUCCESS", null, 0, "{contact_id:CUST001,full_name:Alice}");
            seedCrmSyncRecord("crm-webpower", "CUST002", "CONTACT_SYNC", "CE_TO_CRM", "SUCCESS", null, 0, "{contact_id:CUST002,full_name:Bob}");
            seedCrmSyncRecord("crm-webpower", "CUST003", "CONTACT_SYNC", "CE_TO_CRM", "FAILED", "HTTP 429 Rate limit", 2, "{contact_id:CUST003,full_name:Charlie}");
            seedCrmSyncRecord("crm-webpower", "CUST001", "TAG_SYNC", "CE_TO_CRM", "SUCCESS", null, 0, "{tags:[VIP,HighValue]}");
            seedCrmSyncRecord("crm-webpower", "CUST002", "EVENT_SYNC", "CE_TO_CRM", "SUCCESS", null, 0, "{eventType:ORDER_COMPLETED,orderNo:ORD001}");
            seedCrmSyncRecord("crm-webpower", "CUST001", "CAMPAIGN_SEND", "CE_TO_CRM", "SUCCESS", null, 0, "{campaignId:CAMP001}");
            seedCrmSyncRecord("crm-webpower", "CUST004", "CONTACT_SYNC", "CE_TO_CRM", "PENDING", null, 0, "{contact_id:CUST004,full_name:Diana}");
            seedCrmSyncRecord("crm-webpower", "CUST005", "WEBHOOK", "CRM_TO_CE", "RECEIVED", null, 0, "{eventType:CONTACT_UPDATED,customerId:CUST005}");
        }

        // ========== CRM: Segments ==========
        if (crmSegmentRepository.count() == 0) {
            seedCrmSegment("crm-webpower", "SEG001", "高价值客户", "累计消费超过 10 万的客户", "SEGMENT", "{totalSpend_gte:100000}", 128, true);
            seedCrmSegment("crm-webpower", "SEG002", "VIP 会员", "VIP 等级客户", "TAG", "{vipLevel_in:[VIP-GOLD,VIP-PLATINUM]}", 256, true);
            seedCrmSegment("crm-webpower", "SEG003", "新注册用户", "30 天内新注册的用户", "SEGMENT", "{registrationDate_gte:-30d}", 512, true);
            seedCrmSegment("crm-webpower", "SEG004", "沉睡客户", "90 天未下单的客户", "SEGMENT", "{lastOrderDate_lte:-90d}", 89, true);
            seedCrmSegment("crm-webpower", "SEG005", "生日月客户", "本月生日的客户", "LIST", "{birthDate_month:current}", 45, true);
            seedCrmSegment("crm-webpower", "SEG006", "北京客户", "位于北京的客户", "TAG", "{city_eq:Beijing}", 234, true);
        }

        log.info("Seeding complete: {} featureFlags, {} configs, {} referentials, {} complianceRules, {} stores, {} campaigns, {} products, {} customers, {} workItems, {} approvals, {} orders, {} orderItems, {} orderStatusHistory, {} payments, {} paymentTransactions, {} stocks, {} reservations, {} careTickets, {} reconRecords, {} sagas, {} adapters, {} fieldMappings, {} callLogs, {} interfaces, {} metrics, {} healthChecks, {} configHistory, {} syncRecords, {} switchHistory, {} crmSyncRecords, {} crmSegments",
                featureFlagRepository.count(), configEntryRepository.count(), referentialRepository.count(),
                complianceRuleRepository.count(), storeRepository.count(), campaignRepository.count(),
                productRepository.count(), customerRepository.count(), workItemRepository.count(), approvalRepository.count(),
                orderRepository.count(), orderItemRepository.count(), orderStatusHistoryRepository.count(),
                paymentRepository.count(), paymentTransactionRepository.count(),
                stockRepository.count(), reservationRepository.count(), careTicketRepository.count(),
                reconciliationRecordRepository.count(), sagaInstanceRepository.count(),
                adapterRepository.count(), fieldMappingRepository.count(), callLogRepository.count(),
                adapterInterfaceRepository.count(), adapterMetricRepository.count(),
                adapterHealthCheckRepository.count(), adapterConfigHistoryRepository.count(),
                omsSyncRecordRepository.count(), omsSwitchHistoryRepository.count(),
                crmSyncRecordRepository.count(), crmSegmentRepository.count());
    }

    private record ItemSeed(String sku, String name, int quantity, BigDecimal unitPrice) {}
    private record HistorySeed(String fromStatus, String toStatus, String changedBy, String reason) {}

    private SagaInstance seedSaga(String sagaType, String sagaName, String orderNo, String status, String currentStep, Integer currentStepIndex,
                                  LocalDateTime startedAt, LocalDateTime completedAt, String errorMessage) {
        SagaInstance saga = new SagaInstance();
        saga.setSagaType(sagaType);
        saga.setSagaName(sagaName);
        saga.setOrderNo(orderNo);
        saga.setStatus(status);
        saga.setCurrentStep(currentStep);
        saga.setCurrentStepIndex(currentStepIndex);
        saga.setStartedAt(startedAt);
        saga.setCompletedAt(completedAt);
        saga.setErrorMessage(errorMessage);
        return sagaInstanceRepository.save(saga);
    }

    private void seedSagaStep(Long sagaInstanceId, int sequence, String stepName, String stepType, String status,
                              String inputData, String outputData, String errorMessage,
                              LocalDateTime startedAt, LocalDateTime completedAt) {
        SagaStepLog step = new SagaStepLog();
        step.setSagaInstanceId(sagaInstanceId);
        step.setStepName(stepName);
        step.setStepType(stepType);
        step.setStatus(status);
        step.setInputData(inputData);
        step.setOutputData(outputData);
        step.setErrorMessage(errorMessage);
        step.setSequence(sequence);
        step.setStartedAt(startedAt);
        step.setCompletedAt(completedAt);
        sagaStepLogRepository.save(step);
    }

    private void seedOrder(String orderNo, String status, Long customerId, BigDecimal total, String currency,
                           String cancelReason, List<ItemSeed> items, List<HistorySeed> histories) {
        OrderEntity order = new OrderEntity();
        order.setOrderNo(orderNo);
        order.setStatus(status);
        order.setCustomerId(customerId);
        order.setTotalAmount(total);
        order.setCurrency(currency);
        order.setCancelReason(cancelReason);
        OrderEntity saved = orderRepository.save(order);

        for (ItemSeed item : items) {
            OrderItem oi = new OrderItem();
            oi.setOrderId(saved.getId());
            oi.setSku(item.sku());
            oi.setName(item.name());
            oi.setQuantity(item.quantity());
            oi.setUnitPrice(item.unitPrice());
            oi.setLineTotal(item.unitPrice().multiply(BigDecimal.valueOf(item.quantity())));
            oi.setCurrency(currency);
            orderItemRepository.save(oi);
        }

        for (HistorySeed h : histories) {
            OrderStatusHistory osh = new OrderStatusHistory();
            osh.setOrderId(saved.getId());
            osh.setFromStatus(h.fromStatus());
            osh.setToStatus(h.toStatus());
            osh.setChangedBy(h.changedBy());
            osh.setReason(h.reason());
            orderStatusHistoryRepository.save(osh);
        }
    }

    private void seedAdapter(String vendor, String displayName, String type, String version, String capabilities,
                             String protocol, String baseUrl, int weight, String healthStatus, String description,
                             String endpointUrl, int timeoutMs, String retryPolicy, String authType, String authConfigHint,
                             boolean circuitBreakerEnabled, String circuitBreakerConfig, int rateLimitQps, int slaMs,
                             String ownerTeam, String docUrl) {
        Adapter a = new Adapter();
        a.setVendor(vendor);
        a.setDisplayName(displayName);
        a.setType(type);
        a.setVersion(version);
        a.setCapabilities(capabilities);
        a.setProtocol(protocol);
        a.setBaseUrl(baseUrl);
        a.setWeight(weight);
        a.setHealthStatus(healthStatus);
        a.setDescription(description);
        a.setActive(!"DISABLED".equals(healthStatus));
        a.setLastHeartbeat(LocalDateTime.now());
        a.setEndpointUrl(endpointUrl);
        a.setTimeoutMs(timeoutMs);
        a.setRetryPolicy(retryPolicy);
        a.setAuthType(authType);
        a.setAuthConfigHint(authConfigHint);
        a.setCircuitBreakerEnabled(circuitBreakerEnabled);
        a.setCircuitBreakerConfig(circuitBreakerConfig);
        a.setRateLimitQps(rateLimitQps);
        a.setSlaMs(slaMs);
        a.setOwnerTeam(ownerTeam);
        a.setDocUrl(docUrl);
        adapterRepository.save(a);
    }

    private void seedFieldMapping(String adapterType, String vendor, String sourceField, String targetField,
                                  String transformRule, int sortOrder) {
        FieldMapping fm = new FieldMapping();
        fm.setAdapterType(adapterType);
        fm.setVendor(vendor);
        fm.setSourceField(sourceField);
        fm.setTargetField(targetField);
        fm.setTransformRule(transformRule);
        fm.setStatus("ACTIVE");
        fm.setActive(true);
        fm.setSortOrder(sortOrder);
        fieldMappingRepository.save(fm);
    }

    private void seedCallLog(String adapterVendor, String adapterType, String method, String requestId,
                             String status, int durationMs, String requestBody, String responseBody, String errorMessage) {
        CallLog cl = new CallLog();
        cl.setAdapterVendor(adapterVendor);
        cl.setAdapterType(adapterType);
        cl.setMethod(method);
        cl.setRequestId(requestId);
        cl.setStatus(status);
        cl.setDurationMs(durationMs);
        cl.setRequestBody(requestBody);
        cl.setResponseBody(responseBody);
        cl.setErrorMessage(errorMessage);
        callLogRepository.save(cl);
    }

    private void seedAdapterInterface(String vendor, String code, String name, String method, String path, String description) {
        AdapterInterface i = new AdapterInterface();
        i.setAdapterVendor(vendor);
        i.setInterfaceCode(code);
        i.setInterfaceName(name);
        i.setHttpMethod(method);
        i.setPath(path);
        i.setDescription(description);
        i.setStatus("ACTIVE");
        adapterInterfaceRepository.save(i);
    }

    private void seedAdapterMetric(String vendor, LocalDateTime start, LocalDateTime end,
                                   int total, int success, int fail, BigDecimal rate, int avgLat, int p99, int qps) {
        AdapterMetric m = new AdapterMetric();
        m.setAdapterVendor(vendor);
        m.setWindowStart(start);
        m.setWindowEnd(end);
        m.setTotalCalls(total);
        m.setSuccessCalls(success);
        m.setFailureCalls(fail);
        m.setSuccessRate(rate);
        m.setAvgLatencyMs(avgLat);
        m.setP99LatencyMs(p99);
        m.setQps(qps);
        adapterMetricRepository.save(m);
    }

    private void seedAdapterHealth(String vendor, String type, String url, String result, String detail, int rtMs) {
        AdapterHealthCheck h = new AdapterHealthCheck();
        h.setAdapterVendor(vendor);
        h.setProbeType(type);
        h.setProbeUrl(url);
        h.setResult(result);
        h.setResultDetail(detail);
        h.setResponseTimeMs(rtMs);
        adapterHealthCheckRepository.save(h);
    }

    private void seedAdapterConfigHistory(String vendor, String field, String oldVal, String newVal, String by) {
        AdapterConfigHistory h = new AdapterConfigHistory();
        h.setAdapterVendor(vendor);
        h.setChangeType("UPDATE");
        h.setFieldName(field);
        h.setOldValue(oldVal);
        h.setNewValue(newVal);
        h.setChangedBy(by);
        adapterConfigHistoryRepository.save(h);
    }

    private void seedOmsSyncRecord(String vendor, String orderNo, String syncType, String status, String errorMessage, int retryCount) {
        OmsSyncRecord r = new OmsSyncRecord();
        r.setVendor(vendor);
        r.setOrderNo(orderNo);
        r.setSyncType(syncType);
        r.setStatus(status);
        r.setErrorMessage(errorMessage);
        r.setRetryCount(retryCount);
        omsSyncRecordRepository.save(r);
    }

    private void seedOmsSwitchHistory(String fromVendor, String toVendor, String reason, String operatedBy) {
        OmsSwitchHistory h = new OmsSwitchHistory();
        h.setFromVendor(fromVendor);
        h.setToVendor(toVendor);
        h.setReason(reason);
        h.setOperatedBy(operatedBy);
        omsSwitchHistoryRepository.save(h);
    }

    private void seedCrmSyncRecord(String vendor, String customerId, String syncType, String direction,
                                    String status, String errorMessage, int retryCount, String payload) {
        CrmSyncRecord r = new CrmSyncRecord();
        r.setVendor(vendor);
        r.setCustomerId(customerId);
        r.setSyncType(syncType);
        r.setDirection(direction);
        r.setStatus(status);
        r.setErrorMessage(errorMessage);
        r.setRetryCount(retryCount);
        r.setPayload(payload);
        crmSyncRecordRepository.save(r);
    }

    private void seedCrmSegment(String vendor, String segmentId, String name, String description,
                                 String segmentType, String criteria, int memberCount, boolean active) {
        CrmSegment s = new CrmSegment();
        s.setVendor(vendor);
        s.setSegmentId(segmentId);
        s.setName(name);
        s.setDescription(description);
        s.setSegmentType(segmentType);
        s.setCriteria(criteria);
        s.setMemberCount(memberCount);
        s.setActive(active);
        crmSegmentRepository.save(s);
    }
}
