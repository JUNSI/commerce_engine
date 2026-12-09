package com.deepcommerce.apps.management.orders;

import com.deepcommerce.common.web.dto.OrderPaymentViews;
import com.deepcommerce.common.web.dto.OrderReadViews.Detail;
import com.deepcommerce.platform.jwt.IdentityEndpoint;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.fasterxml.jackson.annotation.JsonInclude;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.reactive.JdkClientHttpConnector;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.util.UriComponentsBuilder;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

@Component
@ConditionalOnProperty(prefix = "ce.admin-order-payment", name = "enabled", havingValue = "true")
class ManagementOrderPayments {
    enum Status { AVAILABLE, UNAVAILABLE }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Section(Status status, List<OrderPaymentViews.Payment> payments, List<OrderPaymentViews.Refund> refunds) {}

    private static final Duration DEADLINE = Duration.ofSeconds(2);
    private static final Section UNAVAILABLE = new Section(Status.UNAVAILABLE, null, null);
    private final ObjectProvider<AdminOrderPaymentAccess> assignments;
    private final ObjectProvider<PaymentOrderReadCredentials> credentials;
    private final URI origin;
    private final WebClient http = WebClient.builder()
            .clientConnector(new JdkClientHttpConnector(HttpClient.newBuilder().connectTimeout(DEADLINE)
                    .followRedirects(HttpClient.Redirect.NEVER).build()))
            .codecs(codecs -> codecs.defaultCodecs().maxInMemorySize(512 * 1024)).build();

    ManagementOrderPayments(ObjectProvider<AdminOrderPaymentAccess> assignments,
            ObjectProvider<PaymentOrderReadCredentials> credentials,
            @Value("${ce.admin-order-payment.payment-origin:}") String origin, Environment environment) {
        this.assignments = assignments;
        this.credentials = credentials;
        this.origin = origin(origin, environment);
    }

    Section read(String subject, TransactionScope scope, Detail order) {
        if (!permitted(subject, scope)) {
            return null;
        }
        if (origin == null || order.orderNo() == null || order.orderNo().isBlank()) {
            return UNAVAILABLE;
        }
        try {
            var source = credentials.getIfUnique();
            String bearer = source == null ? null : source.authorization(scope).filter(ManagementOrderPayments::validBearer).orElse(null);
            if (bearer == null) {
                return UNAVAILABLE;
            }
            var snapshot = http.get().uri(uri(scope, order)).accept(MediaType.APPLICATION_JSON).header(HttpHeaders.AUTHORIZATION, bearer)
                    .exchangeToMono(response -> response.statusCode().value() == 200
                            && response.headers().asHttpHeaders().getOrEmpty(OrderPaymentViews.CONTRACT_HEADER)
                                .equals(List.of(OrderPaymentViews.CONTRACT_VERSION))
                            ? response.bodyToMono(OrderPaymentViews.Snapshot.class) : Mono.empty())
                    .block(DEADLINE);
            return valid(snapshot, scope, order) ? new Section(Status.AVAILABLE, snapshot.payments(), snapshot.refunds()) : UNAVAILABLE;
        } catch (RuntimeException failure) {
            return UNAVAILABLE;
        }
    }

    private boolean permitted(String subject, TransactionScope scope) {
        try {
            var access = assignments.getIfUnique();
            return access != null && access.allows(subject, scope).orElse(false);
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    private URI uri(TransactionScope scope, Detail order) {
        return UriComponentsBuilder.fromUri(origin).replacePath(OrderPaymentViews.INTERNAL_PATH)
                .pathSegment(Long.toString(order.id())).queryParam("tenant", "{tenant}")
                .queryParam("maison", "{maison}").queryParam("market", "{market}").queryParam("seller", "{seller}")
                .queryParam("orderNumber", "{orderNumber}").encode().buildAndExpand(Map.of(
                        "tenant", scope.tenantId().value(), "maison", scope.maisonId().value(),
                        "market", scope.marketId().value(), "seller", scope.sellingLegalEntityId().value(),
                        "orderNumber", order.orderNo())).toUri();
    }

    private static boolean valid(OrderPaymentViews.Snapshot snapshot, TransactionScope scope, Detail order) {
        if (snapshot == null || !scope.equals(snapshot.scope()) || snapshot.orderId() != order.id()
                || !order.orderNo().equals(snapshot.orderNumber()) || snapshot.payments() == null || snapshot.refunds() == null
                || snapshot.payments().size() > OrderPaymentViews.MAX_ROWS || snapshot.refunds().size() > OrderPaymentViews.MAX_ROWS) {
            return false;
        }
        var paymentIds = new HashSet<Long>();
        for (var payment : snapshot.payments()) {
            if (payment == null || payment.id() == null || payment.id() <= 0 || !paymentIds.add(payment.id())
                    || !Long.valueOf(order.id()).equals(payment.orderId()) || !order.orderNo().equals(payment.orderNumber())) {
                return false;
            }
        }
        var refundIds = new HashSet<Long>();
        return snapshot.refunds().stream().allMatch(refund -> refund != null && refund.id() != null && refund.id() > 0
                && refundIds.add(refund.id()) && paymentIds.contains(refund.paymentId()));
    }

    private static boolean validBearer(String value) {
        return value.length() <= 16_384 && value.regionMatches(true, 0, "Bearer ", 0, 7)
                && !value.substring(7).isBlank() && value.codePoints().noneMatch(Character::isISOControl);
    }

    private static URI origin(String value, Environment environment) {
        try {
            URI uri = IdentityEndpoint.requireTrustedUri(value, environment);
            return uri.getPath().isEmpty() || "/".equals(uri.getPath()) ? uri : null;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }
}
