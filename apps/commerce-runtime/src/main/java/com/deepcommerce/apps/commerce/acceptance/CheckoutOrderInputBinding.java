package com.deepcommerce.apps.commerce.acceptance;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import org.springframework.stereotype.Component;

import java.io.InputStream;

/**
 * Binds raw JSON input to {@link CheckoutOrderInput}.
 */
@Component
@RequiredArgsConstructor
public class CheckoutOrderInputBinding {

    private final ObjectMapper objectMapper;

    @SneakyThrows
    public CheckoutOrderInput bind(String channel, InputStream inputStream) {
        CheckoutOrderInput input = objectMapper.readValue(inputStream, CheckoutOrderInput.class);
        return new CheckoutOrderInput(
            channel,
            input.storeCode(),
            input.currency(),
            input.customerId(),
            input.items(),
            input.quoteId(),
            input.cartId(),
            input.checkoutCartId(),
            input.totalAmount(),
            input.notificationChannel(),
            input.notificationRecipient(),
            input.notificationLocale(),
            input.shippingAddressJson()
        );
    }
}
