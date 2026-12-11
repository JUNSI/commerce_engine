package com.deepcommerce.apps.commerce.ownership;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Renders order data as CSV.
 */
@Component
public class OrderCsvRenderer {

    public String render(List<CommerceOrderReporting.OrderSummary> orders) {
        StringBuilder sb = new StringBuilder();
        sb.append("orderNo,status,totalAmount,currency,customerId\n");
        for (CommerceOrderReporting.OrderSummary o : orders) {
            sb.append(String.format("%s,%s,%s,%s,%s\n",
                o.orderNo(), o.status(), o.totalAmount(), o.currency(), o.customerId()));
        }
        return sb.toString();
    }
}
