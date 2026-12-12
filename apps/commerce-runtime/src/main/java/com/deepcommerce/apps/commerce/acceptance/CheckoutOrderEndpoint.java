package com.deepcommerce.apps.commerce.acceptance;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.io.ByteArrayInputStream;
import java.io.IOException;

@RestController
@Profile("commerce-api")
@ConditionalOnProperty(prefix = "ce.checkout.http", name = "enabled", havingValue = "true")
class CheckoutOrderEndpoint {
    private final CommerceIdentityVerifier identities;
    private final ObjectProvider<CheckoutAdmissionAuthority> authorities;
    private final OrderAcceptanceCommand acceptance;
    private final CheckoutOrderInputBinding inputs;
    private final ObjectMapper mapper;
    private final QuotedOrderWrites quotedOrders;

    CheckoutOrderEndpoint(CommerceIdentityVerifier identities, ObjectProvider<CheckoutAdmissionAuthority> authorities,
            OrderAcceptanceCommand acceptance, ObjectMapper mapper, QuotedOrderWrites quotedOrders) {
        this.identities = identities;
        this.authorities = authorities;
        this.acceptance = acceptance;
        this.inputs = new CheckoutOrderInputBinding(mapper);
        this.mapper = mapper;
        this.quotedOrders = quotedOrders;
    }

    record OrderEnvelope(OrderData data) {}
    record OrderData(String orderId, long version) {}
    record ErrorEnvelope(String code, String message, long timestamp) {}

    @PostMapping(path = "/api/v1/orders", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<OrderEnvelope> create(
            @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestHeader(name = "Idempotency-Key", required = false) String key,
            @RequestHeader(name = "X-Channel", required = false) String channel,
            HttpServletRequest request) throws IOException {
        var caller = identities.authenticateService(authorization);
        var authority = authorities.getIfUnique();
        if (authority == null) {
            throw new DcException(DcErrorCode.INTERNAL_ERROR, true);
        }
        var input = inputs.bind(channel, request.getInputStream());
        var scope = authority.authorize(caller, input);
        var result = acceptance.acceptCheckout(caller, scope, key, input, authority, false);
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(new OrderEnvelope(new OrderData(Long.toString(result.orderId()), result.version())));
    }

    record LegacyEnvelope(QuotedOrderWrites.LegacyOrder data) {}

    @PostMapping(path = "/internal/commerce/checkout/orders", consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<LegacyEnvelope> createLegacy(
            @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestHeader(name = "Idempotency-Key", required = false) String key,
            @RequestHeader(name = "X-Channel", required = false) String channel,
            HttpServletRequest request) throws IOException {
        var caller = identities.authenticateService(authorization);
        var authority = authorities.getIfUnique();
        if (!(authority instanceof ConfiguredCheckoutAdmissionAuthority)) {
            throw new DcException(DcErrorCode.INTERNAL_ERROR, true);
        }
        var delegation = caller.checkoutDelegation();
        if (delegation == null) {
            throw new DcException(DcErrorCode.FORBIDDEN);
        }
        var body = request.getInputStream().readNBytes(65_537);
        if (body.length > 65_536) {
            throw new DcException(DcErrorCode.INVALID_REQUEST);
        }
        ObjectNode fields;
        try {
            JsonNode parsed = mapper.readerFor(JsonNode.class).with(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
                    .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS, DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                    .readValue(body);
            if (!(parsed instanceof ObjectNode object)) {
                throw new DcException(DcErrorCode.INVALID_REQUEST);
            }
            fields = object;
        } catch (com.fasterxml.jackson.core.JsonProcessingException invalid) {
            throw new DcException(DcErrorCode.INVALID_REQUEST);
        }
        var requestedBuyer = fields.get("customerId");
        if (requestedBuyer != null && (!(requestedBuyer.isTextual() || requestedBuyer.isIntegralNumber())
                || !Long.toString(delegation.buyerId()).equals(requestedBuyer.asText()))) {
            throw new DcException(DcErrorCode.FORBIDDEN);
        }
        if (!fields.has("cartId")) fields.put("cartId", delegation.cartId());
        if (!fields.has("shippingAddress")) fields.putObject("shippingAddress");
        if (!fields.has("draft")) fields.put("draft", true);
        var input = inputs.bind(channel, new ByteArrayInputStream(mapper.writeValueAsBytes(fields)));
        var scope = authority.authorize(caller, input);
        var accepted = acceptance.acceptCheckout(caller, scope, key, input, authority, true);
        var result = quotedOrders.legacyResponse(scope, delegation.buyerId(), channel, accepted);
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(new LegacyEnvelope(result));
    }

    @ExceptionHandler(DcException.class)
    ResponseEntity<ErrorEnvelope> requestFailure(DcException failure) {
        HttpStatus status = switch (failure.getErrorCode()) {
            case INVALID_REQUEST -> HttpStatus.BAD_REQUEST;
            case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case CONFLICT, CHECKOUT_REQUOTE_REQUIRED -> HttpStatus.CONFLICT;
            case NOT_FOUND, ORDER_NOT_FOUND -> HttpStatus.UNPROCESSABLE_ENTITY;
            default -> failure.isRetryable() ? HttpStatus.SERVICE_UNAVAILABLE : HttpStatus.INTERNAL_SERVER_ERROR;
        };
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
                .body(new ErrorEnvelope(failure.getErrorCode().getCode(), failure.getErrorCode().getMessage(),
                        System.currentTimeMillis()));
    }
}
