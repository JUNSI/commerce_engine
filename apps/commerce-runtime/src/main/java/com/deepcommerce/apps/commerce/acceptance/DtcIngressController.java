package com.deepcommerce.apps.commerce.acceptance;

import com.deepcommerce.apps.commerce.fulfillment.FulfillmentProcessService;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier;
import com.deepcommerce.apps.commerce.identity.ServiceScopeGrants;
import com.deepcommerce.apps.commerce.quote.PriceBook;
import com.deepcommerce.apps.commerce.quote.PriceBookRepository;
import com.deepcommerce.apps.commerce.quote.QuoteService;
import com.deepcommerce.cart.application.service.CartOwnershipService;
import com.deepcommerce.cart.application.service.CartService;
import com.deepcommerce.cart.domain.entity.Cart;
import com.deepcommerce.cart.domain.entity.CartItem;
import com.deepcommerce.common.web.dto.Result;
import com.deepcommerce.common.web.idempotency.Idempotent;
import com.deepcommerce.common.web.ownership.OwnershipEnforcementFilter;
import com.deepcommerce.order.domain.entity.Order;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.trace.TraceContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Unified DTC touchpoint ingress (web / mini_program / crc / retail / popup / family):
 * basket -> split checkout -> quote -> order -> payment-intent facade. Channels are
 * validated (marketplace channels rejected; extended channels gated by
 * ce.channels.extended-enabled), tenant/Maison/market/sellingEntity ownership scope is
 * enforced, and mutating calls require Idempotency-Key with replay stored by @Idempotent.
 */
@RestController
@RequestMapping("/api/v1/dtc")
@Profile("commerce-api")
@RequiredArgsConstructor
public class DtcIngressController {

    private static final Set<String> BASE_CHANNELS = Set.of("web", "crc", "retail");
    private static final Set<String> EXTENDED_CHANNELS = Set.of("mini_program", "popup", "family");
    private static final Set<String> MARKETPLACE_CHANNELS = Set.of("tmall", "taobao", "marketplace", "marketplace2", "jd", "douyin", "pdd");

    private final CommerceIdentityVerifier identities;
    private final CartService cartService;
    private final QuoteService quoteService;
    private final CommerceOrderAcceptanceService acceptanceService;
    private final FulfillmentProcessService fulfillmentProcessService;
    private final PriceBookRepository priceBookRepository;
    private final DtcChannelIdentityClient channelIdentityClient;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();

    @Value("${ce.channels.extended-enabled:false}")
    private boolean channelsExtendedEnabled;

    @Value("${ce.dtc.channel-identity-enforcement.enabled:false}")
    private boolean channelIdentityEnforcementEnabled;

    @Value("${ce.payment.url:}")
    private String paymentUrl;

    public static String normalizeChannel(String raw, boolean extendedEnabled) {
        String channel = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT).replace('-', '_');
        if (channel.equals("miniprogram") || channel.equals("mini")) channel = "mini_program";
        if (MARKETPLACE_CHANNELS.contains(channel)) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Marketplace channel '" + channel + "' is read-only and cannot use the DTC ingress");
        }
        if (EXTENDED_CHANNELS.contains(channel)) {
            if (!extendedEnabled) {
                throw new DcException(DcErrorCode.FORBIDDEN,
                    "Extended channel '" + channel + "' is disabled (ce.channels.extended-enabled=false)");
            }
            return channel;
        }
        if (BASE_CHANNELS.contains(channel)) return channel;
        throw new DcException(DcErrorCode.INVALID_REQUEST,
            "Unsupported DTC channel: " + raw + " (supported: web, crc, retail, and when enabled mini_program, popup, family)");
    }

    private static String channelLabel(String channel) {
        return channel.toUpperCase(Locale.ROOT);
    }

    private CommerceIdentityVerifier.Caller authorize(String authorization) {
        try {
            CommerceIdentityVerifier.Caller caller = identities.authenticateService(
                authorization, ServiceScopeGrants.ORDER_WRITE);
            TransactionScope scope = TransactionScopeContext.require();
            if (!scope.getTenantId().equals(caller.tenant())) {
                throw new DcException(DcErrorCode.FORBIDDEN,
                    "Tenant scope does not match authenticated service caller");
            }
            if ("group".equalsIgnoreCase(scope.getTenantId())) {
                throw new DcException(DcErrorCode.FORBIDDEN,
                    "Group workspace cannot use DTC commercial ingress");
            }
            return caller;
        } catch (IllegalArgumentException e) {
            throw new DcException(e.getMessage() != null && e.getMessage().startsWith("Service token is missing")
                ? DcErrorCode.FORBIDDEN : DcErrorCode.UNAUTHORIZED, e.getMessage());
        }
    }

    private CartOwnershipService.CartScope cartScope(HttpServletRequest http, Map<String, Object> body) {
        TransactionScope scope = TransactionScopeContext.require();
        String customerId = firstNonBlank(
            body == null ? null : text(body.get("customerId")),
            http.getHeader(OwnershipEnforcementFilter.HEADER_CUSTOMER_ID));
        String sessionId = firstNonBlank(
            body == null ? null : text(body.get("sessionId")),
            http.getHeader(OwnershipEnforcementFilter.HEADER_SESSION_ID));
        return new CartOwnershipService.CartScope(
            scope.getTenantId(),
            firstNonBlank(scope.getMaisonId(), scope.getTenantId()),
            firstNonBlank(scope.getMarketId(), "cn"),
            firstNonBlank(scope.getSellingEntityId(), "DEFAULT"),
            customerId,
            sessionId);
    }

    /**
     * Optional fail-closed channel client/device enforcement at the DTC ingress. When enabled,
     * management-runtime remains the single source of truth for channel clients, store scope,
     * scopes, quota, revocation and device certificate bindings; any validation failure blocks
     * the request before cart/order mutation.
     */
    private void enforceChannelIdentity(String normalizedChannel, Map<String, Object> body,
                                        HttpServletRequest http) {
        if (!channelIdentityEnforcementEnabled) return;
        String clientId = text(http.getHeader("X-CE-Channel-Client-Id"));
        String clientSecret = text(http.getHeader("X-CE-Channel-Client-Secret"));
        if (clientId == null || clientSecret == null) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Channel client credentials are required (X-CE-Channel-Client-Id / X-CE-Channel-Client-Secret)");
        }
        TransactionScope scope = TransactionScopeContext.require();
        String managementChannel = managementChannel(normalizedChannel);
        String storeCode = body == null ? null : text(body.get("storeCode"));
        Map<String, Object> clientBody = new LinkedHashMap<>();
        clientBody.put("clientId", clientId);
        clientBody.put("clientSecret", clientSecret);
        clientBody.put("tenantId", scope.getTenantId());
        clientBody.put("channel", managementChannel);
        clientBody.put("requiredScope", "order:write");
        if (storeCode != null) clientBody.put("storeCode", storeCode);
        channelIdentityClient.validateClient(scope, clientBody);

        if ("CRC".equals(managementChannel) || "RETAIL".equals(managementChannel)) {
            String deviceId = text(http.getHeader("X-CE-Device-Id"));
            String fingerprint = text(http.getHeader("X-CE-Device-Fingerprint"));
            if (deviceId == null || fingerprint == null) {
                throw new DcException(DcErrorCode.FORBIDDEN,
                    "Bound device credentials are required for channel " + normalizedChannel
                        + " (X-CE-Device-Id / X-CE-Device-Fingerprint)");
            }
            Map<String, Object> deviceBody = new LinkedHashMap<>();
            deviceBody.put("deviceId", deviceId);
            deviceBody.put("certificateFingerprint", fingerprint);
            deviceBody.put("channel", managementChannel);
            if (storeCode != null) deviceBody.put("storeCode", storeCode);
            channelIdentityClient.validateDevice(scope, deviceBody);
        }
    }

    private static String managementChannel(String normalizedChannel) {
        return switch (normalizedChannel) {
            case "web" -> "WEB";
            case "crc" -> "CRC";
            case "retail", "popup", "family" -> "RETAIL";
            case "mini_program" -> "MINI_PROGRAM";
            default -> normalizedChannel.toUpperCase(Locale.ROOT);
        };
    }

    private void requireIdempotency(String key) {
        if (key == null || key.isBlank()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "Idempotency-Key header is required for DTC writes");
        }
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/{channel}/baskets")
    @Idempotent(ttlMinutes = 1440)
    public ResponseEntity<?> createBasket(@PathVariable String channel,
                                          @RequestHeader("Authorization") String authorization,
                                          @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                          @RequestBody(required = false) Map<String, Object> body,
                                          HttpServletRequest http) {
        try {
            requireIdempotency(idempotencyKey);
            authorize(authorization);
            String normalized = normalizeChannel(channel, channelsExtendedEnabled);
            if (body == null) throw new DcException(DcErrorCode.INVALID_REQUEST, "basket body is required");
            enforceChannelIdentity(normalized, body, http);
            CartOwnershipService.CartScope cartScope = cartScope(http, body);
            String currency = firstNonBlank(text(body.get("currency")), "CNY").toUpperCase(Locale.ROOT);
            String storeCode = text(body.get("storeCode"));
            Cart cart = cartService.createCart(
                "retail".equals(normalized) ? "InStore" : "OnlineSales",
                channelLabel(normalized), currency, storeCode,
                cartScope.customerId(), null, text(body.get("boutiqueCode")), "dtc-ingress", null, null, cartScope);
            List<Map<String, Object>> added = new ArrayList<>();
            Object rawItems = body.get("items");
            if (rawItems instanceof List<?> list) {
                for (Object raw : list) {
                    if (!(raw instanceof Map<?, ?> item)) continue;
                    String sku = text(item.get("sku"));
                    if (sku == null) throw new DcException(DcErrorCode.INVALID_REQUEST, "item sku is required");
                    int qty = item.get("quantity") instanceof Number n ? n.intValue()
                        : item.get("qty") instanceof Number n ? n.intValue() : 0;
                    if (qty <= 0) throw new DcException(DcErrorCode.INVALID_REQUEST, "item quantity must be positive");
                    PriceBook price = priceBookRepository.findBySkuAndActiveTrue(sku)
                        .orElseThrow(() -> new DcException(DcErrorCode.INVALID_REQUEST, "Unknown active SKU: " + sku));
                    cartService.addItem(cart.getCartNo(), sku, qty, text(item.get("lineServices")),
                        price.getUnitPrice().toPlainString(), price.getCurrency(), cartScope);
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("sku", sku);
                    row.put("quantity", qty);
                    row.put("unitPrice", price.getUnitPrice());
                    row.put("currency", price.getCurrency());
                    added.add(row);
                }
            }
            Map<String, Object> view = cartView(cart, cartScope);
            view.put("items", added);
            return ResponseEntity.status(HttpStatus.CREATED).body(Result.ok(view, TraceContext.getOrCreate()));
        } catch (DcException e) {
            return error(e);
        } catch (IllegalStateException e) {
            return scopeError(e);
        }
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/{channel}/baskets/{cartNo}/items")
    @Idempotent(ttlMinutes = 1440)
    public ResponseEntity<?> addItem(@PathVariable String channel,
                                     @PathVariable String cartNo,
                                     @RequestHeader("Authorization") String authorization,
                                     @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                     @RequestBody(required = false) Map<String, Object> body,
                                     HttpServletRequest http) {
        try {
            requireIdempotency(idempotencyKey);
            authorize(authorization);
            String normalized = normalizeChannel(channel, channelsExtendedEnabled);
            enforceChannelIdentity(normalized, body, http);
            CartOwnershipService.CartScope cartScope = cartScope(http, body);
            if (body == null) throw new DcException(DcErrorCode.INVALID_REQUEST, "item body is required");
            String sku = text(body.get("sku"));
            if (sku == null) throw new DcException(DcErrorCode.INVALID_REQUEST, "sku is required");
            int qty = body.get("quantity") instanceof Number n ? n.intValue()
                : body.get("qty") instanceof Number n ? n.intValue() : 0;
            if (qty <= 0) throw new DcException(DcErrorCode.INVALID_REQUEST, "quantity must be positive");
            PriceBook price = priceBookRepository.findBySkuAndActiveTrue(sku)
                .orElseThrow(() -> new DcException(DcErrorCode.INVALID_REQUEST, "Unknown active SKU: " + sku));
            Cart cart = cartService.addItem(cartNo, sku, qty, text(body.get("lineServices")),
                price.getUnitPrice().toPlainString(), price.getCurrency(), cartScope);
            return ResponseEntity.ok(Result.ok(cartView(cart, cartScope), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return error(e);
        } catch (IllegalStateException e) {
            return scopeError(e);
        }
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/{channel}/baskets/{cartNo}/checkout")
    @Idempotent(ttlMinutes = 1440)
    public ResponseEntity<?> splitCheckout(@PathVariable String channel,
                                           @PathVariable String cartNo,
                                           @RequestHeader("Authorization") String authorization,
                                           @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                           @RequestBody(required = false) Map<String, Object> body,
                                           HttpServletRequest http) {
        try {
            requireIdempotency(idempotencyKey);
            authorize(authorization);
            String normalized = normalizeChannel(channel, channelsExtendedEnabled);
            enforceChannelIdentity(normalized, body, http);
            CartOwnershipService.CartScope cartScope = cartScope(http, body);
            Cart master = cartService.findByCartNo(cartNo, cartScope);
            List<CartService.SplitLine> lines = new ArrayList<>();
            Object rawLines = body == null ? null : body.get("lines");
            if (rawLines instanceof List<?> list && !list.isEmpty()) {
                for (Object raw : list) {
                    if (!(raw instanceof Map<?, ?> line)) continue;
                    String lineId = text(line.get("lineId"));
                    int qty = line.get("quantity") instanceof Number n ? n.intValue() : 0;
                    if (lineId == null || qty <= 0) {
                        throw new DcException(DcErrorCode.INVALID_REQUEST, "checkout line requires lineId and positive quantity");
                    }
                    lines.add(new CartService.SplitLine(lineId, qty));
                }
            } else {
                List<CartItem> open = cartService.findItemsByCartId(master.getId(), cartScope);
                for (CartItem item : open) {
                    if ("Open".equals(item.getLineStatus()) && item.getQty() != null && item.getQty() > 0) {
                        lines.add(new CartService.SplitLine(item.getLineId(), item.getQty()));
                    }
                }
            }
            if (lines.isEmpty()) throw new DcException(DcErrorCode.INVALID_REQUEST, "No open basket lines to check out");
            Cart checkout = cartService.splitCheckout(master.getId(), lines, cartScope);
            return ResponseEntity.status(HttpStatus.CREATED)
                .body(Result.ok(cartView(checkout, cartScope), TraceContext.getOrCreate()));
        } catch (DcException e) {
            return error(e);
        } catch (IllegalStateException e) {
            return scopeError(e);
        }
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/{channel}/quotes")
    @Idempotent(ttlMinutes = 1440)
    public ResponseEntity<?> createQuote(@PathVariable String channel,
                                         @RequestHeader("Authorization") String authorization,
                                         @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                         @RequestBody(required = false) Map<String, Object> body,
                                         HttpServletRequest http) {
        try {
            requireIdempotency(idempotencyKey);
            CommerceIdentityVerifier.Caller caller = authorize(authorization);
            String normalized = normalizeChannel(channel, channelsExtendedEnabled);
            if (body == null) throw new DcException(DcErrorCode.INVALID_REQUEST, "quote body is required");
            enforceChannelIdentity(normalized, body, http);
            CartOwnershipService.CartScope cartScope = cartScope(http, body);
            QuoteService.QuoteRequest request = new QuoteService.QuoteRequest();
            request.setChannel(channelLabel(normalized));
            request.setStoreCode(text(body.get("storeCode")));
            request.setCustomerId(firstNonBlank(text(body.get("customerId")), cartScope.customerId()));
            request.setCurrency(firstNonBlank(text(body.get("currency")), "CNY"));
            request.setCartId(text(body.get("cartId")));
            request.setCheckoutCartId(text(body.get("checkoutCartId")));
            if (request.getCartId() == null && request.getCheckoutCartId() == null) {
                throw new DcException(DcErrorCode.INVALID_REQUEST, "cartId or checkoutCartId is required");
            }
            Object rawCustomization = body.get("customization");
            if (rawCustomization instanceof Map<?, ?> map) {
                Map<String, String> customization = new LinkedHashMap<>();
                for (Map.Entry<?, ?> entry : map.entrySet()) {
                    if (entry.getValue() != null) customization.put(String.valueOf(entry.getKey()), String.valueOf(entry.getValue()));
                }
                request.setCustomization(customization);
            }
            Map<String, Object> quote = quoteService.createQuote(caller, request, authorization);
            return ResponseEntity.status(HttpStatus.CREATED)
                .body(Result.ok(quote, TraceContext.getOrCreate()));
        } catch (DcException e) {
            return error(e);
        } catch (IllegalStateException e) {
            return scopeError(e);
        }
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/{channel}/orders")
    @Idempotent(ttlMinutes = 1440)
    public ResponseEntity<?> createOrder(@PathVariable String channel,
                                         @RequestHeader("Authorization") String authorization,
                                         @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                         @RequestBody(required = false) Map<String, Object> body,
                                         HttpServletRequest http) {
        try {
            requireIdempotency(idempotencyKey);
            CommerceIdentityVerifier.Caller caller = authorize(authorization);
            String normalized = normalizeChannel(channel, channelsExtendedEnabled);
            if (body == null) throw new DcException(DcErrorCode.INVALID_REQUEST, "order body is required");
            enforceChannelIdentity(normalized, body, http);
            String quoteNo = text(body.get("quoteNo"));
            if (quoteNo == null) throw new DcException(DcErrorCode.INVALID_REQUEST, "quoteNo is required");
            String notificationChannel = text(body.get("notificationChannel"));
            String notificationRecipient = text(body.get("notificationRecipient"));
            String notificationLocale = text(body.get("notificationLocale"));
            if (body.get("notification") instanceof Map<?, ?> notification) {
                if (notificationChannel == null) notificationChannel = text(notification.get("channel"));
                if (notificationRecipient == null) notificationRecipient = text(notification.get("recipient"));
                if (notificationLocale == null) notificationLocale = text(notification.get("locale"));
            }
            Object rawShippingAddress = body.get("shippingAddress") != null
                ? body.get("shippingAddress") : body.get("deliveryAddress");
            String shippingAddressJson = null;
            if (rawShippingAddress instanceof String shipping) {
                shippingAddressJson = shipping.isBlank() ? null : shipping;
            } else if (rawShippingAddress != null) {
                try {
                    shippingAddressJson = objectMapper.writeValueAsString(rawShippingAddress);
                } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
                    throw new DcException(DcErrorCode.INVALID_REQUEST,
                        "shippingAddress is not serializable");
                }
            }
            CheckoutOrderInput input = new CheckoutOrderInput(
                channelLabel(normalized),
                text(body.get("storeCode")),
                text(body.get("currency")),
                firstNonBlank(text(body.get("customerId")),
                    http.getHeader(OwnershipEnforcementFilter.HEADER_CUSTOMER_ID)),
                null,
                quoteNo,
                text(body.get("cartId")),
                text(body.get("checkoutCartId")),
                null,
                notificationChannel,
                notificationRecipient,
                notificationLocale,
                shippingAddressJson);
            Order order = acceptanceService.accept(caller, input, idempotencyKey);
            Map<String, Object> view = new LinkedHashMap<>();
            view.put("orderId", order.getId());
            view.put("orderNo", order.getOrderNo());
            view.put("status", order.getStatus());
            view.put("riskDecision", order.getRiskDecision());
            view.put("crmIdentityVerified", order.getCrmIdentityVerified());
            view.put("channel", order.getChannel());
            view.put("totalAmount", order.getTotalAmount());
            view.put("currency", order.getCurrency());
            view.put("quoteNo", quoteNo);
            if (fulfillmentProcessService.isEnabled() && "DRAFT".equals(order.getStatus())) {
                fulfillmentProcessService.startOrchestration(TransactionScopeContext.require(), order, quoteNo)
                    .ifPresent(process -> {
                        view.put("fulfillmentProcessNo", process.get("processNo"));
                        view.put("fulfillmentStatus", process.get("status"));
                    });
            }
            return ResponseEntity.status("REJECTED".equals(order.getStatus())
                    ? HttpStatus.UNPROCESSABLE_ENTITY
                    : ("PENDING_REVIEW".equals(order.getStatus()) || "RISK_UNAVAILABLE".equals(order.getStatus())
                        ? HttpStatus.ACCEPTED : HttpStatus.CREATED))
                .body(Result.ok(view, TraceContext.getOrCreate()));
        } catch (DcException e) {
            return error(e);
        } catch (IllegalStateException e) {
            return scopeError(e);
        }
    }

    @RequirePermission("oc:order:handle")
    @PostMapping("/{channel}/payment-intents")
    @Idempotent(ttlMinutes = 1440)
    public ResponseEntity<?> createPaymentIntent(@PathVariable String channel,
                                                 @RequestHeader("Authorization") String authorization,
                                                 @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                                 @RequestBody(required = false) Map<String, Object> body,
                                                 HttpServletRequest http) {
        try {
            requireIdempotency(idempotencyKey);
            authorize(authorization);
            String normalized = normalizeChannel(channel, channelsExtendedEnabled);
            if (body == null) throw new DcException(DcErrorCode.INVALID_REQUEST, "payment intent body is required");
            enforceChannelIdentity(normalized, body, http);
            if (paymentUrl == null || paymentUrl.isBlank()) {
                throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                    "ce.payment.url is not configured; cannot create payment intent for DTC ingress");
            }
            Map<String, Object> payload = new LinkedHashMap<>(body);
            payload.put("channel", channelLabel(normalized));
            TransactionScope scope = TransactionScopeContext.require();
            String base = paymentUrl.replaceAll("/+$", "");
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(base + "/api/v1/payment-intents"))
                .timeout(Duration.ofSeconds(5))
                .header("Content-Type", "application/json")
                .header("Authorization", authorization)
                .header("Idempotency-Key", idempotencyKey)
                .header("X-CE-Tenant-Id", scope.getTenantId());
            if (scope.getMaisonId() != null) builder.header("X-CE-Maison-Id", scope.getMaisonId());
            if (scope.getMarketId() != null) builder.header("X-CE-Market-Id", scope.getMarketId());
            if (scope.getSellingEntityId() != null) builder.header("X-CE-Selling-Entity-Id", scope.getSellingEntityId());
            String traceId = TraceContext.getTraceId().orElse(null);
            if (traceId != null) builder.header(TraceContext.TRACE_ID_HEADER, traceId);
            builder.POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(payload)));
            HttpResponse<String> response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            Map<String, Object> parsed = response.body() == null || response.body().isBlank()
                ? new LinkedHashMap<>() : objectMapper.readValue(response.body(), Map.class);
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                    "Payment runtime rejected DTC payment intent: HTTP " + response.statusCode());
            }
            return ResponseEntity.status(HttpStatus.CREATED)
                .body(Result.ok(parsed.containsKey("data") ? parsed.get("data") : parsed, TraceContext.getOrCreate()));
        } catch (DcException e) {
            return error(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return error(new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE, "Payment facade interrupted"));
        } catch (Exception e) {
            return error(new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "Payment facade failed: " + e.getClass().getSimpleName()));
        }
    }

    private Map<String, Object> cartView(Cart cart, CartOwnershipService.CartScope scope) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("cartId", cart.getId());
        view.put("cartNo", cart.getCartNo());
        view.put("type", cart.getType());
        view.put("channel", cart.getChannel());
        view.put("storeCode", cart.getStore());
        view.put("customerId", cart.getCustomerId());
        view.put("cartStatus", cart.getCartStatus());
        view.put("totalAmount", cart.getTotalAmount());
        view.put("currency", cart.getCurrency());
        List<Map<String, Object>> items = new ArrayList<>();
        if (cart.getId() != null) {
            for (CartItem item : cartService.findItemsByCartId(cart.getId(), scope)) {
                Map<String, Object> line = new LinkedHashMap<>();
                line.put("lineId", item.getLineId());
                line.put("sku", item.getSkuId());
                line.put("quantity", item.getQty());
                line.put("status", item.getLineStatus());
                line.put("unitPrice", item.getUnitPriceAmount());
                line.put("currency", item.getUnitPriceCurrency());
                line.put("masterLineId", item.getMasterCartLineId());
                items.add(line);
            }
        }
        view.put("items", items);
        return view;
    }

    private ResponseEntity<?> error(DcException e) {
        HttpStatus status = switch (e.getErrorCode()) {
            case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
            case FORBIDDEN, DETECTION_RISK_REJECT -> HttpStatus.FORBIDDEN;
            case NOT_FOUND, ORDER_NOT_FOUND -> HttpStatus.NOT_FOUND;
            case INVALID_REQUEST -> HttpStatus.BAD_REQUEST;
            case CONFLICT, INVALID_STATE_TRANSITION, CONCURRENT_UPDATE,
                 INVENTORY_INSUFFICIENT, INVENTORY_RESERVE_FAILED, PAYMENT_FAILED -> HttpStatus.CONFLICT;
            case DEPENDENCY_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
            default -> HttpStatus.INTERNAL_SERVER_ERROR;
        };
        if (e.getErrorCode() == DcErrorCode.DETECTION_RISK_REJECT) status = HttpStatus.UNPROCESSABLE_ENTITY;
        if (e.getErrorCode() == DcErrorCode.CONFLICT && e.getMessage() != null
            && e.getMessage().toLowerCase(Locale.ROOT).contains("rate limit")) {
            status = HttpStatus.TOO_MANY_REQUESTS;
        }
        return ResponseEntity.status(status)
            .body(Result.error(e.getErrorCode().name(), e.getMessage(), TraceContext.getOrCreate()));
    }

    private ResponseEntity<?> scopeError(IllegalStateException e) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
            .body(Result.error("TENANT_SCOPE_REQUIRED", e.getMessage(), TraceContext.getOrCreate()));
    }

    private static String text(Object value) {
        if (value == null) return null;
        String trimmed = String.valueOf(value).trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) return value.trim();
        }
        return null;
    }
}
