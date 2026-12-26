package com.deepcommerce.apps.commerce.quote;

import com.deepcommerce.apps.commerce.customization.CustomizationService;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier;
import com.deepcommerce.apps.commerce.trace.TraceService;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * R2.6 customization journey on quotes: disabled module rejects supplied customization;
 * enabled module persists attributes on quote/lines and echoes them in responses.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CustomizationQuoteTest {

    @Mock PriceBookRepository priceBookRepository;
    @Mock QuoteRepository quoteRepository;
    @Mock QuoteLineRepository quoteLineRepository;
    @Mock TraceService traceService;
    @Mock com.deepcommerce.cart.domain.repository.CartRepository cartRepository;
    @Mock com.deepcommerce.cart.domain.ownership.CartOwnershipRepository cartOwnershipRepository;
    @Mock com.deepcommerce.cart.domain.repository.CartItemRepository cartItemRepository;
    @Mock RuntimePolicyService runtimePolicyService;

    QuoteService service;
    CustomizationService customizationService;
    CommerceIdentityVerifier.Caller caller;

    @BeforeEach
    void setUp() {
        service = new QuoteService(priceBookRepository, quoteRepository, quoteLineRepository,
            cartRepository, cartOwnershipRepository, cartItemRepository, traceService,
            runtimePolicyService, new ObjectMapper());
        ReflectionTestUtils.setField(service, "expiryMinutes", 15L);
        customizationService = new CustomizationService();
        ReflectionTestUtils.setField(service, "customizationService", customizationService);
        when(runtimePolicyService.requireActiveSnapshot(any(), any())).thenReturn(new RuntimePolicyService.Snapshot(
            "REL-TEST-1", "maison-a", "maison-a", null, null, "policy-hash-1", "{\"payment\":{}}",
            "{\"releaseNo\":\"REL-TEST-1\"}", "signature", LocalDateTime.now().minusMinutes(1),
            LocalDateTime.now().plusHours(1), LocalDateTime.now(), "MANAGEMENT"));
        TransactionScopeContext.set(TransactionScope.builder().tenantId("maison-a").maisonId("maison-a").build());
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

    private QuoteService.QuoteRequest request(Map<String, String> quoteCustomization,
                                              Map<String, String> lineCustomization) {
        QuoteService.QuoteRequest req = new QuoteService.QuoteRequest();
        req.setChannel("web");
        req.setCurrency("CNY");
        req.setCustomization(quoteCustomization);
        QuoteService.QuoteItemRequest item = new QuoteService.QuoteItemRequest();
        item.setSku("SKU-1");
        item.setQuantity(2);
        item.setCustomization(lineCustomization);
        req.setItems(List.of(item));
        return req;
    }

    @Test
    void disabledModuleRejectsQuoteAndLineCustomization() {
        ReflectionTestUtils.setField(customizationService, "enabled", false);

        DcException quoteLevel = assertThrows(DcException.class,
            () -> service.createQuote(caller, request(Map.of("giftWrap", "gold"), null)));
        assertEquals(DcErrorCode.INVALID_REQUEST, quoteLevel.getErrorCode());
        assertTrue(quoteLevel.getMessage().contains("customization module disabled"));

        DcException lineLevel = assertThrows(DcException.class,
            () -> service.createQuote(caller, request(null, Map.of("engraving", "AB"))));
        assertEquals(DcErrorCode.INVALID_REQUEST, lineLevel.getErrorCode());
        assertTrue(lineLevel.getMessage().contains("customization module disabled"));

        verify(quoteRepository, never()).save(any());
        verify(quoteLineRepository, never()).saveAll(any());
    }

    @Test
    void absentCustomizationModuleBeanStillFailsClosed() {
        ReflectionTestUtils.setField(service, "customizationService", null);
        DcException error = assertThrows(DcException.class,
            () -> service.createQuote(caller, request(Map.of("giftWrap", "gold"), null)));
        assertEquals(DcErrorCode.INVALID_REQUEST, error.getErrorCode());
        assertTrue(error.getMessage().contains("customization module disabled"));
        verify(quoteRepository, never()).save(any());
    }

    @Test
    void enabledModulePersistsAndEchoesCustomization() {
        ReflectionTestUtils.setField(customizationService, "enabled", true);
        Map<String, String> quoteCustom = new LinkedHashMap<>();
        quoteCustom.put("giftWrap", "gold");
        Map<String, String> lineCustom = new LinkedHashMap<>();
        lineCustom.put("engraving", "AB");

        Map<String, Object> view = service.createQuote(caller, request(quoteCustom, lineCustom));

        assertEquals(quoteCustom, view.get("customization"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> lines = (List<Map<String, Object>>) view.get("lines");
        assertEquals(lineCustom, lines.get(0).get("customization"));
        assertEquals(new BigDecimal("398.00"), view.get("totalAmount"));

        ArgumentCaptor<Quote> quoteCaptor = ArgumentCaptor.forClass(Quote.class);
        verify(quoteRepository).save(quoteCaptor.capture());
        Quote saved = quoteCaptor.getValue();
        assertNotNull(saved.getCustomizationJson());
        assertTrue(saved.getCustomizationJson().contains("giftWrap"));
        assertTrue(saved.getSnapshotJson().contains("\"customization\""));
        assertEquals(64, saved.getContentHash().length());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<QuoteLine>> lineCaptor = ArgumentCaptor.forClass(List.class);
        verify(quoteLineRepository).saveAll(lineCaptor.capture());
        QuoteLine savedLine = lineCaptor.getValue().get(0);
        assertNotNull(savedLine.getCustomizationJson());
        assertTrue(savedLine.getCustomizationJson().contains("engraving"));

        // Read-back echoes the persisted attributes.
        when(quoteRepository.findByTenantIdAndQuoteNo("maison-a", saved.getQuoteNo()))
            .thenReturn(Optional.of(saved));
        when(quoteLineRepository.findByQuoteId(saved.getId())).thenReturn(List.of(savedLine));
        Map<String, Object> readBack = service.getQuote("maison-a", saved.getQuoteNo());
        assertEquals(quoteCustom, readBack.get("customization"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> readLines = (List<Map<String, Object>>) readBack.get("lines");
        assertEquals(lineCustom, readLines.get(0).get("customization"));
    }

    @Test
    void enabledModuleWithoutCustomizationKeepsLegacyResponseShape() {
        ReflectionTestUtils.setField(customizationService, "enabled", true);
        Map<String, Object> view = service.createQuote(caller, request(null, null));
        assertFalse(view.containsKey("customization"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> lines = (List<Map<String, Object>>) view.get("lines");
        assertFalse(lines.get(0).containsKey("customization"));

        ArgumentCaptor<Quote> quoteCaptor = ArgumentCaptor.forClass(Quote.class);
        verify(quoteRepository).save(quoteCaptor.capture());
        assertNull(quoteCaptor.getValue().getCustomizationJson());
        assertFalse(quoteCaptor.getValue().getSnapshotJson().contains("customization"));
    }

    @Test
    void invalidCustomizationEntriesAreRejectedWhenEnabled() {
        ReflectionTestUtils.setField(customizationService, "enabled", true);
        Map<String, String> blankKey = new LinkedHashMap<>();
        blankKey.put("  ", "value");
        assertEquals(DcErrorCode.INVALID_REQUEST, assertThrows(DcException.class,
            () -> service.createQuote(caller, request(blankKey, null))).getErrorCode());

        Map<String, String> tooMany = new LinkedHashMap<>();
        for (int i = 0; i <= CustomizationService.MAX_ENTRIES; i++) {
            tooMany.put("key" + i, "v");
        }
        assertEquals(DcErrorCode.INVALID_REQUEST, assertThrows(DcException.class,
            () -> service.createQuote(caller, request(tooMany, null))).getErrorCode());
        verify(quoteRepository, never()).save(any());
    }
}
