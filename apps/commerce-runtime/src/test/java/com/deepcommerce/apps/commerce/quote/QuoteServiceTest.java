package com.deepcommerce.apps.commerce.quote;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier;
import com.deepcommerce.apps.commerce.trace.TraceService;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class QuoteServiceTest {

    @Mock PriceBookRepository priceBookRepository;
    @Mock QuoteRepository quoteRepository;
    @Mock QuoteLineRepository quoteLineRepository;
    @Mock TraceService traceService;
    @Mock com.deepcommerce.cart.domain.repository.CartRepository cartRepository;
    @Mock com.deepcommerce.cart.domain.ownership.CartOwnershipRepository cartOwnershipRepository;
    @Mock com.deepcommerce.cart.domain.repository.CartItemRepository cartItemRepository;
    @Mock RuntimePolicyService runtimePolicyService;

    QuoteService service;
    CommerceIdentityVerifier.Caller caller;

    @BeforeEach
    void setUp() {
        service = new QuoteService(priceBookRepository, quoteRepository, quoteLineRepository,
            cartRepository, cartOwnershipRepository, cartItemRepository, traceService,
            runtimePolicyService, new ObjectMapper());
        ReflectionTestUtils.setField(service, "expiryMinutes", 15L);
        when(runtimePolicyService.requireActiveSnapshot(any(), any())).thenReturn(new RuntimePolicyService.Snapshot(
            "REL-TEST-1", "maison-a", "maison-a", null, null, "policy-hash-1", "{\"payment\":{}}",
            "{\"releaseNo\":\"REL-TEST-1\"}", "signature", java.time.LocalDateTime.now().minusMinutes(1),
            java.time.LocalDateTime.now().plusHours(1), java.time.LocalDateTime.now(), "MANAGEMENT"));
        TransactionScopeContext.set(TransactionScope.builder()
            .tenantId("maison-a").maisonId("maison-a").build());
        caller = new CommerceIdentityVerifier.Caller("maison-a", CommerceIdentityVerifier.Kind.SERVICE,
            "ce-local-dev", "commerce-api", "admin", false);

        PriceBook price = new PriceBook();
        price.setSku("SKU-1");
        price.setProductName("Synthetic Product");
        price.setCurrency("CNY");
        price.setUnitPrice(new BigDecimal("199.00"));
        price.setSource("SYNTHETIC_PRICE_BOOK");
        price.setActive(true);
        when(priceBookRepository.findBySkuAndActiveTrue("SKU-1")).thenReturn(Optional.of(price));
        when(quoteRepository.save(any())).thenAnswer(inv -> {
            Quote q = inv.getArgument(0);
            if (q.getId() == null) q.setId(5L);
            return q;
        });
        when(quoteLineRepository.saveAll(any())).thenAnswer(inv -> inv.getArgument(0));
    }

    @AfterEach
    void tearDown() {
        TransactionScopeContext.clear();
    }

    private QuoteService.QuoteRequest request(String price) {
        QuoteService.QuoteRequest req = new QuoteService.QuoteRequest();
        req.setChannel("web");
        req.setCustomerTier("gold");
        req.setCurrency("CNY");
        QuoteService.QuoteItemRequest item = new QuoteService.QuoteItemRequest();
        item.setSku("SKU-1");
        item.setQuantity(2);
        if (price != null) item.setPrice(new BigDecimal(price));
        req.setItems(List.of(item));
        return req;
    }

    @Test
    void createsTrustedQuoteFromServerPriceBookWithSnapshotAndHash() {
        Map<String, Object> quote = service.createQuote(caller, request("199.00"));

        assertEquals("ACTIVE", quote.get("status"));
        assertEquals(new BigDecimal("398.00"), quote.get("totalAmount"));
        assertEquals("TRUSTED_PRICE_BOOK", quote.get("source"));
        assertNotNull(quote.get("quoteNo"));
        assertEquals(64, String.valueOf(quote.get("contentHash")).length());
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> lines = (List<Map<String, Object>>) quote.get("lines");
        assertEquals(1, lines.size());
        assertEquals("SKU-1", lines.get(0).get("sku"));
        assertEquals("SYNTHETIC_PRICE_BOOK", lines.get(0).get("priceSource"));
        verify(traceService).record(eq("maison-a"), anyString(), eq("commerce-runtime"), eq("Quote"),
            eq("quote"), eq("success"), anyString(), anyMap());
    }

    @Test
    void rejectsClientSuppliedPriceThatDoesNotMatchTrustedPriceSource() {
        DcException error = assertThrows(DcException.class,
            () -> service.createQuote(caller, request("1.00")));
        assertTrue(error.getMessage().contains("trusted price source"));
        verify(quoteRepository, never()).save(any());
    }

    @Test
    void rejectsGroupWorkspaceAndEmptyLines() {
        TransactionScopeContext.set(TransactionScope.builder().tenantId("group").maisonId(null).build());
        assertThrows(DcException.class, () -> service.createQuote(caller, request("199.00")));

        TransactionScopeContext.set(TransactionScope.builder().tenantId("maison-a").maisonId("maison-a").build());
        QuoteService.QuoteRequest empty = new QuoteService.QuoteRequest();
        empty.setItems(List.of());
        assertThrows(DcException.class, () -> service.createQuote(caller, empty));
    }
}
