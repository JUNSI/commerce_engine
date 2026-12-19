package com.deepcommerce.cart.adapter.web;

import com.deepcommerce.cart.application.service.CartService;
import com.deepcommerce.cart.domain.entity.Cart;
import com.deepcommerce.cart.domain.entity.CartItem;
import com.deepcommerce.common.web.ownership.OwnershipEnforcementFilter;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CartAdminControllerTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @MockBean private CartService cartService;

    @Test
    void shouldCreateCartWithTenantHeaders() throws Exception {
        Cart cart = new Cart();
        cart.setCartNo("CRT001");
        when(cartService.createCart(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(),
                eq("TENANT_A"), eq("MAISON_X"), eq("MARKET_CN"), any())).thenReturn(cart);

        mockMvc.perform(post("/admin/api/v1/carts")
                        .header(OwnershipEnforcementFilter.HEADER_TENANT_ID, "TENANT_A")
                        .header(OwnershipEnforcementFilter.HEADER_MAISON_ID, "MAISON_X")
                        .header(OwnershipEnforcementFilter.HEADER_MARKET_ID, "MARKET_CN")
                        .header(OwnershipEnforcementFilter.HEADER_SELLING_ENTITY_ID, "SELLER_01")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"type":"OnlineSales","channel":"Web","currency":"CNY","store":"STORE01","customerId":"CUST001"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.cartNo").value("CRT001"));
    }

    @Test
    void shouldGetCartByCartNo() throws Exception {
        Cart cart = new Cart();
        cart.setCartNo("CRT001");
        cart.setCustomerId("CUST001");
        when(cartService.findByCartNo("CRT001", "TENANT_A", "MAISON_X", "CUST001", "MARKET_CN", "SELLER_01")).thenReturn(cart);

        mockMvc.perform(get("/admin/api/v1/carts/CRT001")
                        .header(OwnershipEnforcementFilter.HEADER_TENANT_ID, "TENANT_A")
                        .header(OwnershipEnforcementFilter.HEADER_MAISON_ID, "MAISON_X")
                        .header(OwnershipEnforcementFilter.HEADER_MARKET_ID, "MARKET_CN")
                        .header(OwnershipEnforcementFilter.HEADER_SELLING_ENTITY_ID, "SELLER_01")
                        .header(OwnershipEnforcementFilter.HEADER_CUSTOMER_ID, "CUST001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.cartNo").value("CRT001"));
    }

    @Test
    void shouldAddItemToCart() throws Exception {
        Cart cart = new Cart();
        cart.setCartNo("CRT001");
        cart.setCustomerId("CUST001");
        when(cartService.addItem("CRT001", "SKU001", 2, "GiftWrap", "TENANT_A", "MAISON_X", "CUST001", "MARKET_CN", "SELLER_01")).thenReturn(cart);

        mockMvc.perform(post("/admin/api/v1/carts/CRT001/items")
                        .header(OwnershipEnforcementFilter.HEADER_TENANT_ID, "TENANT_A")
                        .header(OwnershipEnforcementFilter.HEADER_MAISON_ID, "MAISON_X")
                        .header(OwnershipEnforcementFilter.HEADER_MARKET_ID, "MARKET_CN")
                        .header(OwnershipEnforcementFilter.HEADER_SELLING_ENTITY_ID, "SELLER_01")
                        .header(OwnershipEnforcementFilter.HEADER_CUSTOMER_ID, "CUST001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"skuId":"SKU001","qty":2,"lineServices":"GiftWrap"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.cartNo").value("CRT001"));
    }

    @Test
    void shouldUpdateItemQty() throws Exception {
        Cart cart = new Cart();
        cart.setCartNo("CRT001");
        cart.setCustomerId("CUST001");
        when(cartService.updateItemQty("CRT001", "LINE001", 5, "TENANT_A", "MAISON_X", "CUST001", "MARKET_CN", "SELLER_01")).thenReturn(cart);

        mockMvc.perform(put("/admin/api/v1/carts/CRT001/items/LINE001")
                        .header(OwnershipEnforcementFilter.HEADER_TENANT_ID, "TENANT_A")
                        .header(OwnershipEnforcementFilter.HEADER_MAISON_ID, "MAISON_X")
                        .header(OwnershipEnforcementFilter.HEADER_MARKET_ID, "MARKET_CN")
                        .header(OwnershipEnforcementFilter.HEADER_SELLING_ENTITY_ID, "SELLER_01")
                        .header(OwnershipEnforcementFilter.HEADER_CUSTOMER_ID, "CUST001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"qty":5}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.cartNo").value("CRT001"));
    }

    @Test
    void shouldRemoveItemFromCart() throws Exception {
        Cart cart = new Cart();
        cart.setCartNo("CRT001");
        cart.setCustomerId("CUST001");
        when(cartService.removeItem("CRT001", "LINE001", "TENANT_A", "MAISON_X", "CUST001", "MARKET_CN", "SELLER_01")).thenReturn(cart);

        mockMvc.perform(delete("/admin/api/v1/carts/CRT001/items/LINE001")
                        .header(OwnershipEnforcementFilter.HEADER_TENANT_ID, "TENANT_A")
                        .header(OwnershipEnforcementFilter.HEADER_MAISON_ID, "MAISON_X")
                        .header(OwnershipEnforcementFilter.HEADER_MARKET_ID, "MARKET_CN")
                        .header(OwnershipEnforcementFilter.HEADER_SELLING_ENTITY_ID, "SELLER_01")
                        .header(OwnershipEnforcementFilter.HEADER_CUSTOMER_ID, "CUST001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.cartNo").value("CRT001"));
    }

    @Test
    void shouldCheckoutCart() throws Exception {
        Cart cart = new Cart();
        cart.setCartNo("CRT001");
        cart.setId(1L);
        cart.setCustomerId("CUST001");
        Cart checkedOut = new Cart();
        checkedOut.setCartNo("CRT001");
        checkedOut.setCartStatus("CheckedOut");

        when(cartService.findByCartNo("CRT001", "TENANT_A", "MAISON_X", "CUST001", "MARKET_CN", "SELLER_01")).thenReturn(cart);
        when(cartService.checkout(1L, "Beijing", "Beijing", "Personal", "TENANT_A", "MAISON_X", "CUST001", "MARKET_CN", "SELLER_01")).thenReturn(checkedOut);

        mockMvc.perform(post("/admin/api/v1/carts/CRT001/checkout")
                        .header(OwnershipEnforcementFilter.HEADER_TENANT_ID, "TENANT_A")
                        .header(OwnershipEnforcementFilter.HEADER_MAISON_ID, "MAISON_X")
                        .header(OwnershipEnforcementFilter.HEADER_MARKET_ID, "MARKET_CN")
                        .header(OwnershipEnforcementFilter.HEADER_SELLING_ENTITY_ID, "SELLER_01")
                        .header(OwnershipEnforcementFilter.HEADER_CUSTOMER_ID, "CUST001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"shippingAddress":"Beijing","billingAddress":"Beijing","invoiceType":"Personal"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.cartStatus").value("CheckedOut"));
    }

    @Test
    void shouldListCartItems() throws Exception {
        Cart cart = new Cart();
        cart.setCartNo("CRT001");
        cart.setId(1L);
        cart.setCustomerId("CUST001");
        CartItem item = new CartItem();
        item.setLineId("LINE001");
        item.setSkuId("SKU001");
        item.setQty(2);

        when(cartService.findByCartNo("CRT001", "TENANT_A", "MAISON_X", "CUST001", "MARKET_CN", "SELLER_01")).thenReturn(cart);
        when(cartService.findItemsByCartId(1L)).thenReturn(List.of(item));

        mockMvc.perform(get("/admin/api/v1/carts/CRT001/items")
                        .header(OwnershipEnforcementFilter.HEADER_TENANT_ID, "TENANT_A")
                        .header(OwnershipEnforcementFilter.HEADER_MAISON_ID, "MAISON_X")
                        .header(OwnershipEnforcementFilter.HEADER_MARKET_ID, "MARKET_CN")
                        .header(OwnershipEnforcementFilter.HEADER_SELLING_ENTITY_ID, "SELLER_01")
                        .header(OwnershipEnforcementFilter.HEADER_CUSTOMER_ID, "CUST001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].lineId").value("LINE001"));
    }
}
