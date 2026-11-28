package com.deepcommerce.common.web.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Value;

import java.math.BigDecimal;

@Value
public class Money {

    String currency;
    String amount;

    @JsonCreator
    public Money(@JsonProperty("currency") String currency,
                 @JsonProperty("amount") String amount) {
        this.currency = currency;
        this.amount = amount;
    }

    public static Money of(String currency, BigDecimal amount) {
        return new Money(currency, amount != null ? amount.toPlainString() : null);
    }

    public static Money of(String currency, String amount) {
        return new Money(currency, amount);
    }
}
