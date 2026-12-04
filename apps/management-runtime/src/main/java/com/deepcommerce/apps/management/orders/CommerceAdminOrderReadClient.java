package com.deepcommerce.apps.management.orders;

import com.deepcommerce.apps.management.orders.ManagementAdminOrders.Scope;
import com.deepcommerce.common.web.dto.OrderReadViews;
import com.deepcommerce.common.web.dto.OrderReadViews.Detail;
import com.deepcommerce.common.web.dto.OrderReadViews.Filter;
import com.deepcommerce.common.web.dto.OrderReadViews.Owned;
import com.deepcommerce.common.web.dto.OrderReadViews.Summary;
import com.deepcommerce.common.web.dto.PageResult;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.jwt.IdentityEndpoint;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.deepcommerce.apps.management.orders.ManagementAdminOrders.unavailable;

@Component
class CommerceAdminOrderReadClient {
    private static final Duration DEADLINE = Duration.ofSeconds(4);
    private static final ParameterizedTypeReference<Owned<PageResult<Summary>>> PAGE = new ParameterizedTypeReference<>() {};
    private static final ParameterizedTypeReference<Owned<Detail>> DETAIL = new ParameterizedTypeReference<>() {};
    private final URI origin;
    private final ObjectProvider<CommerceOrderReadCredentials> credentials;
    private final WebClient http = WebClient.builder()
            .clientConnector(new JdkClientHttpConnector(HttpClient.newBuilder().connectTimeout(DEADLINE)
                    .followRedirects(HttpClient.Redirect.NEVER).build()))
            .codecs(codecs -> codecs.defaultCodecs().maxInMemorySize(512 * 1024)).build();

    CommerceAdminOrderReadClient(@Value("${ce.admin-order-read.commerce-origin:}") String origin,
            Environment environment, ObjectProvider<CommerceOrderReadCredentials> credentials) {
        this.origin = origin(origin, environment);
        this.credentials = credentials;
    }

    PageResult<Summary> list(Scope scope, Filter filter) {
        var values = new LinkedHashMap<String, Object>();
        values.put("page", filter.page());
        values.put("size", filter.size());
        values.put("status", filter.status());
        values.put("search", filter.search());
        values.put("orderNumber", filter.orderNumber());
        values.put("customerId", filter.customerId());
        values.put("startDate", filter.startDate());
        values.put("endDate", filter.endDate());
        values.put("sort", filter.sort());
        var result = read(scope, null, values, PAGE);
        long offset = (long) filter.page() * filter.size();
        long remaining = result.getTotal() - offset;
        if (result.getPage() != filter.page() || result.getSize() != filter.size() || result.getTotal() < 0
                || result.getData() == null || result.getData().size() != Math.min(filter.size(), Math.max(0, remaining))
                || !Boolean.valueOf(remaining > filter.size()).equals(result.getHasNext())
                || result.getData().stream().anyMatch(row -> row == null || row.id() <= 0
                        || row.channel() == null || !scope.channels().contains(row.channel()))) {
            throw unavailable();
        }
        return result;
    }

    Detail detail(Scope scope, long id) {
        var result = read(scope, id, Map.of(), DETAIL);
        if (result.id() != id || result.channel() == null || !scope.channels().contains(result.channel())
                || result.items() == null || result.history() == null) {
            throw unavailable();
        }
        return result;
    }

    private <T> T read(Scope scope, Long id, Map<String, Object> values, ParameterizedTypeReference<Owned<T>> type) {
        URI uri = uri(scope, id, values);
        try {
            var source = credentials.getIfUnique();
            if (source == null) {
                throw unavailable();
            }
            String bearer = source.authorization(scope.ownership()).filter(CommerceAdminOrderReadClient::validBearer)
                    .orElseThrow(ManagementAdminOrders::unavailable);
            var result = http.get().uri(uri).accept(MediaType.APPLICATION_JSON).header(HttpHeaders.AUTHORIZATION, bearer)
                    .exchangeToMono(response -> {
                        if (!response.headers().asHttpHeaders().getOrEmpty(OrderReadViews.CONTRACT_HEADER)
                                .equals(List.of(OrderReadViews.CONTRACT_VERSION))) {
                            return Mono.error(unavailable());
                        }
                        return switch (response.statusCode().value()) {
                            case 200 -> response.bodyToMono(type);
                            case 400 -> Mono.error(new DcException(DcErrorCode.INVALID_REQUEST));
                            case 404 -> Mono.error(id == null ? unavailable() : new DcException(DcErrorCode.ORDER_NOT_FOUND));
                            default -> Mono.error(unavailable());
                        };
                    }).block(DEADLINE);
            if (result == null || !scope.ownership().equals(result.scope()) || result.data() == null) {
                throw unavailable();
            }
            return result.data();
        } catch (DcException expected) {
            throw expected;
        } catch (RuntimeException failure) {
            throw unavailable();
        }
    }

    private URI uri(Scope scope, Long id, Map<String, Object> values) {
        if (origin == null) {
            throw unavailable();
        }
        var builder = UriComponentsBuilder.fromUri(origin).replacePath(OrderReadViews.INTERNAL_PATH);
        if (id != null) {
            builder.pathSegment(Long.toString(id));
        }
        var params = new LinkedHashMap<>(values);
        var owner = scope.ownership();
        params.put("tenant", owner.tenantId().value());
        params.put("maison", owner.maisonId().value());
        params.put("market", owner.marketId().value());
        params.put("seller", owner.sellingLegalEntityId().value());
        params.put("channels", String.join(",", scope.channels().stream().sorted().toList()));
        if (!scope.stores().isEmpty()) {
            params.put("stores", String.join(",", scope.stores().stream().sorted().toList()));
        }
        params.entrySet().removeIf(entry -> entry.getValue() == null);
        params.forEach((name, value) -> builder.queryParam(name, "{" + name + "}"));
        return builder.encode().buildAndExpand(params).toUri();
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
