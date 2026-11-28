package com.deepcommerce.platform.money;

import lombok.Value;
import java.math.BigDecimal;

@Value
public class Money {
    String currency;
    BigDecimal amount;

    public static Money of(String currency, BigDecimal amount) {
        return new Money(currency, amount);
    }

    public static Money of(String currency, String amount) {
        return new Money(currency, new BigDecimal(amount));
    }
}
