package com.deepcommerce.apps.commerce.quote;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

@Slf4j
@Component
@RequiredArgsConstructor
public class CommerceSyntheticDataInitializer {

    private final PriceBookRepository priceBookRepository;

    @Value("${ce.synthetic.enabled:false}")
    private boolean syntheticEnabled;

    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void seedWhenEnabled() {
        if (!syntheticEnabled) {
            return;
        }
        seed("RING-001", "RING Solitaire", "128000.00");
        seed("NECK-001", "Necklace Iconic", "52000.00");
        seed("WATCH-001", "Watch Classic", "88000.00");
        seed("SKU-001", "Synthetic Product 001", "199.00");
        seed("SKU-002", "Synthetic Product 002", "299.00");
        seed("BAG-001", "Leather Bag", "25000.00");
        log.info("[Synthetic] Commerce price book seed ready");
    }

    private void seed(String sku, String name, String price) {
        if (priceBookRepository.existsById(sku)) {
            return;
        }
        PriceBook item = new PriceBook();
        item.setSku(sku);
        item.setProductName(name);
        item.setCurrency("CNY");
        item.setUnitPrice(new BigDecimal(price));
        item.setSource("SYNTHETIC_PRICE_BOOK");
        item.setPriceVersion("synthetic-v1");
        item.setActive(true);
        priceBookRepository.save(item);
    }
}
