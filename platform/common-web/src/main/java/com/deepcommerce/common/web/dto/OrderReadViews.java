package com.deepcommerce.common.web.dto;

import com.deepcommerce.platform.ownership.TransactionScope;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

/** Order views shared by the Commerce owner and the Management gateway. */
public final class OrderReadViews {
    public static final String INTERNAL_PATH = "/internal/commerce/admin-orders";
    public static final String CONTRACT_HEADER = "X-CE-Admin-Orders";
    public static final String CONTRACT_VERSION = "v1";

    private OrderReadViews() {}

    public record Filter(String status, String search, String orderNumber, Long customerId,
                         LocalDate startDate, LocalDate endDate, int page, int size, String sort) {
        public Filter {
            if (page < 0 || size < 1 || size > 200 || (customerId != null && customerId <= 0)
                    || (startDate != null && (startDate.getYear() < 1000 || startDate.getYear() > 9999))
                    || (endDate != null && (endDate.getYear() < 1000 || endDate.getYear() >= 9999))
                    || (startDate != null && endDate != null && startDate.isAfter(endDate))) {
                throw new IllegalArgumentException("Invalid order page or filter");
            }
            status = optional(status, 24);
            search = optional(search, 100);
            orderNumber = optional(orderNumber, 32);
            sort = sort == null ? "createdAt,desc" : sort;
            if (!sort.equals("createdAt,asc") && !sort.equals("createdAt,desc")) {
                throw new IllegalArgumentException("Unsupported order sort");
            }
        }

        public boolean oldestFirst() {
            return sort.equals("createdAt,asc");
        }
    }

    public record Owned<T>(TransactionScope scope, T data) {}

    public record Summary(long id, String orderNo, String status, Long customerId,
                          BigDecimal totalAmount, String currency, String channel, String createdAt) {}

    public record Detail(long id, String orderNo, String status, Long customerId, BigDecimal totalAmount,
                         String currency, String channel, String createdAt, String riskDecision,
                         List<Item> items, List<History> history,
                         @JsonInclude(JsonInclude.Include.NON_NULL) SagaTrace saga,
                         @JsonInclude(JsonInclude.Include.NON_NULL) LogisticsTrace logistics) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record SagaTrace(SagaAvailability status, List<Workflow> workflows) {}

    public enum SagaAvailability { AVAILABLE, UNAVAILABLE }

    public record Workflow(long id, String type, String status, Boolean dryRun, List<WorkflowStep> steps) {}

    public record WorkflowStep(long id, int index, String name, String status, Boolean compensated,
                               String startedAt, String completedAt) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record LogisticsTrace(LogisticsAvailability status, List<ShipmentObservation> observations) {}

    public enum LogisticsAvailability { AVAILABLE, NO_OBSERVATIONS, UNAVAILABLE }

    public record ShipmentObservation(String shipmentId, String carrier, String kind, String occurredAt) {}

    public record Item(long id, String sku, String name, int quantity, BigDecimal unitPrice,
                       BigDecimal lineTotal, String currency) {}

    public record History(long id, String fromStatus, String toStatus, String changedBy, String reason, String createdAt) {}

    public static boolean hasBoundedChannels(Set<String> channels) {
        return channels != null && !channels.isEmpty() && channels.size() <= 64
                && channels.stream().allMatch(channel -> channel != null && channel.matches("[A-Za-z0-9_-]{1,16}"));
    }

    public static boolean hasBoundedStores(Set<String> stores) {
        return stores != null && stores.size() <= 64 && stores.stream().allMatch(store -> store != null
                && !store.isBlank() && store.equals(store.strip()) && store.codePointCount(0, store.length()) <= 32
                && !store.contains(",") && store.codePoints().noneMatch(Character::isISOControl));
    }

    private static String optional(String value, int maxLength) {
        if (value == null || value.isBlank()) {
            return null;
        }
        if (value.length() > maxLength || value.codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Invalid order filter");
        }
        return value;
    }
}
