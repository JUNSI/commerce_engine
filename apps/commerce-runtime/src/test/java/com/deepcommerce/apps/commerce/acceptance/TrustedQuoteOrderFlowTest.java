package com.deepcommerce.apps.commerce.acceptance;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier;
import com.deepcommerce.apps.commerce.quote.OrderQuoteLinkRepository;
import com.deepcommerce.apps.commerce.quote.PriceBook;
import com.deepcommerce.apps.commerce.quote.PriceBookRepository;
import com.deepcommerce.apps.commerce.quote.QuoteLineRepository;
import com.deepcommerce.apps.commerce.quote.QuoteRepository;
import com.deepcommerce.apps.commerce.quote.QuoteService;
import com.deepcommerce.cart.domain.entity.Cart;
import com.deepcommerce.cart.domain.entity.CartItem;
import com.deepcommerce.cart.domain.ownership.CartOwnership;
import com.deepcommerce.cart.domain.ownership.CartOwnershipRepository;
import com.deepcommerce.cart.domain.repository.CartItemRepository;
import com.deepcommerce.cart.domain.repository.CartLineLinkRepository;
import com.deepcommerce.cart.domain.repository.CartRepository;
import com.deepcommerce.order.domain.entity.Order;
import com.deepcommerce.order.domain.ownership.OrderOwnershipRepository;
import com.deepcommerce.order.domain.repository.OrderItemRepository;
import com.deepcommerce.order.domain.repository.OrderRepository;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.outbox.OutboxEventRepository;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(classes = com.deepcommerce.apps.commerce.CommerceRuntimeApplication.class)
@ActiveProfiles("commerce-api")
@TestPropertySource(properties = {
    "spring.main.web-application-type=servlet",
    "spring.datasource.url=jdbc:h2:mem:p012_flow;DB_CLOSE_DELAY=-1;MODE=MySQL;DATABASE_TO_LOWER=TRUE",
    "spring.datasource.driver-class-name=org.h2.Driver",
    "spring.datasource.username=sa",
    "spring.datasource.password=",
    "spring.jpa.hibernate.ddl-auto=none",
    "spring.rabbitmq.listener.auto-startup=false",
    "ce.risk.simulator-allowed=true",
    "ce.risk.simulated-decision=PASS",
    "ce.quote.enforce=true",
    "ce.synthetic.enabled=false",
    "ce.outbox.relay.enabled=false",
    "ce.identity.jwt.hmac-secret=test-hmac-secret-at-least-32-bytes-long",
    "ce.identity.jwt.require-tenant=true"
})
class TrustedQuoteOrderFlowTest {

    @MockBean(name = "commerceTopology")
    private RabbitAdmin commerceTopology;

    @MockBean
    private com.deepcommerce.apps.commerce.quote.RuntimePolicyService runtimePolicyService;

    @Autowired QuoteService quoteService;
    @Autowired CommerceOrderAcceptanceService acceptanceService;
    @Autowired RiskGateService riskGateService;
    @Autowired PriceBookRepository priceBookRepository;
    @Autowired QuoteRepository quoteRepository;
    @Autowired QuoteLineRepository quoteLineRepository;
    @Autowired OrderQuoteLinkRepository orderQuoteLinkRepository;
    @Autowired OrderRiskDecisionRepository riskDecisionRepository;
    @Autowired OrderRepository orderRepository;
    @Autowired OrderItemRepository orderItemRepository;
    @Autowired OrderOwnershipRepository orderOwnershipRepository;
    @Autowired CartRepository cartRepository;
    @Autowired CartItemRepository cartItemRepository;
    @Autowired CartLineLinkRepository cartLineLinkRepository;
    @Autowired CartOwnershipRepository cartOwnershipRepository;
    @Autowired OutboxEventRepository outboxEventRepository;

    private final TransactionScope scope = TransactionScope.builder()
        .tenantId("maison-a").maisonId("maison-a").marketId("cn")
        .sellingEntityId("entity-a").build();
    private final CommerceIdentityVerifier.Caller caller = new CommerceIdentityVerifier.Caller(
        "maison-a", CommerceIdentityVerifier.Kind.SERVICE, "ce-local-dev", "commerce-api", "svc-1", false);

    @BeforeEach
    void setUp() {
        TransactionScopeContext.set(scope);
        clean();
        PriceBook price = new PriceBook();
        price.setSku("RING-001");
        price.setProductName("RING Solitaire");
        price.setCurrency("CNY");
        price.setUnitPrice(new BigDecimal("128000.00"));
        price.setSource("SYNTHETIC_PRICE_BOOK");
        price.setPriceVersion("synthetic-v1");
        price.setActive(true);
        priceBookRepository.save(price);
        ReflectionTestUtils.setField(riskGateService, "riskUrl", "");
        ReflectionTestUtils.setField(riskGateService, "simulatorAllowed", true);
        ReflectionTestUtils.setField(riskGateService, "simulatedDecision", "PASS");
        ReflectionTestUtils.setField(acceptanceService, "quoteEnforce", true);
        when(runtimePolicyService.requireActiveSnapshot(any(), any())).thenReturn(
            new com.deepcommerce.apps.commerce.quote.RuntimePolicyService.Snapshot(
                "REL-TEST", "maison-a", "maison-a", "cn", "entity-a", "policy-hash", "{}",
                "{}", "sig", LocalDateTime.now().minusMinutes(1), LocalDateTime.now().plusHours(1),
                LocalDateTime.now(), "MANAGEMENT"));
    }

    @AfterEach
    void tearDown() {
        TransactionScopeContext.clear();
    }

    private void clean() {
        riskDecisionRepository.deleteAll();
        orderItemRepository.deleteAll();
        orderQuoteLinkRepository.deleteAll();
        orderOwnershipRepository.deleteAll();
        orderRepository.deleteAll();
        quoteLineRepository.deleteAll();
        quoteRepository.deleteAll();
        cartLineLinkRepository.deleteAll();
        cartItemRepository.deleteAll();
        cartOwnershipRepository.deleteAll();
        cartRepository.deleteAll();
        outboxEventRepository.deleteAll();
        priceBookRepository.deleteAll();
    }

    private Cart createCheckoutCartWithLine(int qty) {
        return createCheckoutCartWithLine(qty, "1");
    }

    private Cart createCheckoutCartWithLine(int qty, String suffix) {
        String masterNo = "CRT-MASTER-" + suffix;
        String checkoutNo = "CRT-CHECKOUT-" + suffix;
        Cart master = new Cart();
        master.setCartNo(masterNo);
        master.setType("OnlineSales");
        master.setChannel("web");
        master.setStore("STORE-SH");
        master.setCustomerId("1001");
        master.setCurrency("CNY");
        master.setCartStatus("InPreparation");
        master.setPaymentState("Pending");
        master = cartRepository.save(master);
        CartOwnership masterOwnership = new CartOwnership();
        masterOwnership.setCartId(master.getId());
        masterOwnership.setTenantId("maison-a");
        masterOwnership.setMaisonId("maison-a");
        masterOwnership.setMarketId("cn");
        masterOwnership.setSellingEntityId("entity-a");
        masterOwnership.setCustomerId(1001L);
        cartOwnershipRepository.save(masterOwnership);

        Cart checkout = new Cart();
        checkout.setCartNo(checkoutNo);
        checkout.setType("Checkout");
        checkout.setChannel("web");
        checkout.setStore("STORE-SH");
        checkout.setCustomerId("1001");
        checkout.setCurrency("CNY");
        checkout.setCartStatus("InPreparation");
        checkout.setPaymentState("Pending");
        checkout.setMasterCartId(masterNo);
        checkout = cartRepository.save(checkout);

        CartOwnership ownership = new CartOwnership();
        ownership.setCartId(checkout.getId());
        ownership.setTenantId("maison-a");
        ownership.setMaisonId("maison-a");
        ownership.setMarketId("cn");
        ownership.setSellingEntityId("entity-a");
        ownership.setCustomerId(1001L);
        cartOwnershipRepository.save(ownership);

        CartItem line = new CartItem();
        line.setCart(checkout);
        line.setLineId("LINE-" + suffix);
        line.setSkuId("RING-001");
        line.setQty(qty);
        line.setLineStatus("Open");
        line.setTransactionType("Standard");
        line.setUnitPriceAmount("128000.00");
        line.setUnitPriceCurrency("CNY");
        line.setVersion(0L);
        cartItemRepository.save(line);
        return checkout;
    }

    private Map<String, Object> createBoundQuote(Cart checkout) {
        String suffix = checkout.getCartNo().substring(checkout.getCartNo().lastIndexOf('-') + 1);
        QuoteService.QuoteRequest request = new QuoteService.QuoteRequest();
        request.setChannel("web");
        request.setCustomerId("1001");
        request.setCustomerTier("vic");
        request.setCurrency("CNY");
        request.setCartId("CRT-MASTER-" + suffix);
        request.setCheckoutCartId(checkout.getCartNo());
        return quoteService.createQuote(caller, request);
    }

    private CheckoutOrderInput orderInput(String quoteNo, BigDecimal total) {
        return new CheckoutOrderInput("web", "STORE-SH", "CNY", "1001",
            List.of(new CheckoutOrderInput.LineItem("RING-001", 1, new BigDecimal("128000.00"))),
            quoteNo, "CRT-MASTER-1", "CRT-CHECKOUT-1", total);
    }

    @Test
    void createsImmutableQuoteLinkedToCheckoutLineAndAcceptsMatchingOrder() {
        Cart checkout = createCheckoutCartWithLine(1);
        Map<String, Object> quote = createBoundQuote(checkout);
        String quoteNo = (String) quote.get("quoteNo");

        assertThat(quote.get("source")).isEqualTo("TRUSTED_PRICE_BOOK");
        assertThat(quote.get("priceSourceVersion")).isEqualTo("synthetic-v1");
        assertThat(quote.get("roundingMode")).isEqualTo("HALF_UP");
        assertThat(quote.get("cartId")).isEqualTo("CRT-MASTER-1");
        assertThat(quote.get("checkoutCartId")).isEqualTo("CRT-CHECKOUT-1");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> lines = (List<Map<String, Object>>) quote.get("lines");
        assertThat(lines).hasSize(1);
        assertThat(lines.get(0).get("checkoutLineId")).isEqualTo("LINE-1");
        assertThat(lines.get(0).get("priceVersion")).isEqualTo("synthetic-v1");
        assertThat(lines.get(0).get("breakdown")).asString().contains("baseUnitPrice");

        Order order = acceptanceService.accept(caller, orderInput(quoteNo, new BigDecimal("128000.00")), "order-key-1");
        assertThat(order.getStatus()).isEqualTo("DRAFT");
        assertThat(order.getRiskDecision()).isEqualTo("PASS");
        assertThat(order.getTotalAmount()).isEqualByComparingTo("128000.00");

        Map<String, Object> readback = acceptanceService.readOrder(scope, order.getOrderNo());
        assertThat(readback.get("quoteNo")).isEqualTo(quoteNo);
        assertThat(readback.get("cartId")).isEqualTo("CRT-MASTER-1");
        assertThat(readback.get("checkoutCartId")).isEqualTo("CRT-CHECKOUT-1");
        assertThat(readback.get("priceSource")).isEqualTo("TRUSTED_PRICE_BOOK");
        assertThat(readback.get("riskDecision")).isEqualTo("PASS");
        assertThat(readback.get("riskSimulated")).isEqualTo(true);
        assertThat(new BigDecimal(String.valueOf(readback.get("itemsTotal")))).isEqualByComparingTo("128000.00");
        assertThat(quoteRepository.findByTenantIdAndQuoteNo("maison-a", quoteNo).orElseThrow().getStatus())
            .isEqualTo("CONSUMED");
        assertThat(outboxEventRepository.count()).isGreaterThanOrEqualTo(1);
        assertThat(orderOwnershipRepository.findVisibleOrderNos(
            "maison-a", "maison-a", "cn", "entity-a")).contains(order.getOrderNo());
        assertThat(orderRepository.countVisible(
            "maison-a", "maison-a", "cn", "entity-a", "DRAFT", null)).isEqualTo(1);
        assertThat(orderRepository.countVisible(
            "maison-b", "maison-b", null, null, null, null)).isZero();
        assertThat(orderRepository.findVisible("maison-a", "maison-a", "cn", "entity-a", "DRAFT",
            org.springframework.data.domain.PageRequest.of(0, 10)).getTotalElements()).isEqualTo(1);
        assertThat(orderRepository.findVisible("maison-b", "maison-b", null, null, null,
            org.springframework.data.domain.PageRequest.of(0, 10)).getTotalElements()).isZero();
        assertThat(orderRepository.searchVisible("maison-a", "maison-a", "cn", "entity-a", "DRAFT",
            "%" + order.getOrderNo().toLowerCase() + "%",
            org.springframework.data.domain.PageRequest.of(0, 10)).getTotalElements()).isEqualTo(1);
        assertThat(orderRepository.searchVisible("maison-a", "maison-a", "cn", "entity-a", "DRAFT",
            "%no-such-order%",
            org.springframework.data.domain.PageRequest.of(0, 10)).getTotalElements()).isZero();

        // Same key + same request replays the original order; different content is rejected.
        Order replay = acceptanceService.accept(caller, orderInput(quoteNo, new BigDecimal("128000.00")), "order-key-1");
        assertThat(replay.getOrderNo()).isEqualTo(order.getOrderNo());
        assertThatThrownBy(() -> acceptanceService.accept(caller,
            orderInput(quoteNo, new BigDecimal("1.00")), "order-key-1"))
            .isInstanceOf(DcException.class);
    }

    @Test
    void paymentSuccessMarksOrderPaidIdempotently() {
        Cart checkout = createCheckoutCartWithLine(1);
        String quoteNo = (String) createBoundQuote(checkout).get("quoteNo");
        Order order = acceptanceService.accept(caller, orderInput(quoteNo, new BigDecimal("128000.00")), "order-key-paid");
        assertThat(order.getStatus()).isEqualTo("DRAFT");

        Map<String, Object> paid = acceptanceService.markOrderPaid(scope, order.getOrderNo(), "PAY-001", "INT-001");
        assertThat(paid.get("status")).isEqualTo("PAID");
        Order reloaded = orderRepository.findByOrderNo(order.getOrderNo()).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo("PAID");
        assertThat(reloaded.getDraftOrder()).isFalse();
        assertThat(outboxEventRepository.findAll())
            .anyMatch(event -> "order.paid.v1".equals(event.getEventType()));

        // Idempotent replay keeps PAID and does not duplicate state changes.
        Map<String, Object> replay = acceptanceService.markOrderPaid(scope, order.getOrderNo(), "PAY-001", "INT-001");
        assertThat(replay.get("status")).isEqualTo("PAID");
    }

    @Test
    void rejectsTamperedTotalAndExpiredQuoteWhileKeepingCart() {
        Cart checkout = createCheckoutCartWithLine(1);
        String quoteNo = (String) createBoundQuote(checkout).get("quoteNo");

        assertThatThrownBy(() -> acceptanceService.accept(caller,
            orderInput(quoteNo, new BigDecimal("1.00")), "tamper-key"))
            .isInstanceOf(DcException.class)
            .hasMessageContaining("total does not match quote");
        assertThat(orderRepository.count()).isZero();
        assertThat(cartRepository.findByCartNo("CRT-CHECKOUT-1")).isPresent();

        // Force expiry and verify cart remains intact for re-quote.
        var quote = quoteRepository.findByTenantIdAndQuoteNo("maison-a", quoteNo).orElseThrow();
        quote.setExpiresAt(LocalDateTime.now().minusMinutes(1));
        quoteRepository.save(quote);
        assertThatThrownBy(() -> acceptanceService.accept(caller,
            orderInput(quoteNo, new BigDecimal("128000.00")), "expired-key"))
            .isInstanceOf(DcException.class)
            .hasMessageContaining("expired");
        assertThat(orderRepository.count()).isZero();
        assertThat(cartItemRepository.findByCartId(checkout.getId())).hasSize(1);
        assertThat(cartItemRepository.findByCartId(checkout.getId()).get(0).getQty()).isEqualTo(1);
    }

    @Test
    void persistsRejectReviewAndRpcFailureWithoutTreatingThemAsPass() {
        // REJECT
        Cart checkout1 = createCheckoutCartWithLine(1, "1");
        String quoteReject = (String) createBoundQuote(checkout1).get("quoteNo");
        ReflectionTestUtils.setField(riskGateService, "simulatedDecision", "REJECT");
        Order rejected = acceptanceService.accept(caller,
            orderInput(quoteReject, new BigDecimal("128000.00")), "reject-key");
        assertThat(rejected.getStatus()).isEqualTo("REJECTED");
        assertThat(rejected.getRiskDecision()).isEqualTo("REJECT");
        assertThat(riskDecisionRepository.findByTenantIdAndOrderNoOrderByIdAsc("maison-a", rejected.getOrderNo()))
            .hasSize(1).first().extracting(OrderRiskDecision::getDecision).isEqualTo("REJECT");
        assertThat(quoteRepository.findByTenantIdAndQuoteNo("maison-a", quoteReject).orElseThrow().getStatus())
            .isEqualTo("REJECTED");
        assertThat(outboxEventRepository.count()).isZero();

        // REVIEW
        ReflectionTestUtils.setField(riskGateService, "simulatedDecision", "REVIEW");
        Cart checkout2 = createCheckoutCartWithLine(1, "2");
        String quoteReview = (String) createBoundQuote(checkout2).get("quoteNo");
        Order review = acceptanceService.accept(caller,
            new CheckoutOrderInput("web", "STORE-SH", "CNY", "1001",
                List.of(new CheckoutOrderInput.LineItem("RING-001", 1, new BigDecimal("128000.00"))),
                quoteReview, "CRT-MASTER-2", "CRT-CHECKOUT-2", new BigDecimal("128000.00")),
            "review-key");
        assertThat(review.getStatus()).isEqualTo("PENDING_REVIEW");
        assertThat(review.getRiskDecision()).isEqualTo("REVIEW");
        assertThat(riskDecisionRepository.findByTenantIdAndOrderNoOrderByIdAsc("maison-a", review.getOrderNo()))
            .hasSize(1).first().extracting(OrderRiskDecision::getDecision).isEqualTo("REVIEW");

        // RPC failure: unreachable provider, simulator disabled -> RPC_ERROR, not PASS.
        ReflectionTestUtils.setField(riskGateService, "simulatorAllowed", false);
        ReflectionTestUtils.setField(riskGateService, "riskUrl", "http://127.0.0.1:1/risk");
        ReflectionTestUtils.setField(riskGateService, "timeoutMs", 200L);
        Cart checkout3 = createCheckoutCartWithLine(1, "3");
        String quoteRpc = (String) createBoundQuote(checkout3).get("quoteNo");
        Order rpc = acceptanceService.accept(caller,
            new CheckoutOrderInput("web", "STORE-SH", "CNY", "1001",
                List.of(new CheckoutOrderInput.LineItem("RING-001", 1, new BigDecimal("128000.00"))),
                quoteRpc, "CRT-MASTER-3", "CRT-CHECKOUT-3", new BigDecimal("128000.00")),
            "rpc-key");
        assertThat(rpc.getStatus()).isEqualTo("RISK_UNAVAILABLE");
        assertThat(rpc.getRiskDecision()).isEqualTo("RPC_ERROR");
        assertThat(riskDecisionRepository.findByTenantIdAndOrderNoOrderByIdAsc("maison-a", rpc.getOrderNo()))
            .hasSize(1).first().extracting(OrderRiskDecision::getDecision).isEqualTo("RPC_ERROR");
        assertThat(outboxEventRepository.count()).isZero();
    }
}
