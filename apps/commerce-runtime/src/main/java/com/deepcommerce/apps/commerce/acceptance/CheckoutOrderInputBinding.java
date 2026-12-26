package com.deepcommerce.apps.commerce.acceptance;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.databind.node.DecimalNode;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.util.Set;
import java.util.TreeMap;

/** Bind and normalize only the fields in the checkout creation contract. */
@org.springframework.stereotype.Component
@org.springframework.context.annotation.Profile("commerce-api")
final class CheckoutOrderInputBinding {
    private static final int MAX_REQUEST_BYTES = 64 * 1024;
    private static final int MAX_NESTING = 32;
    private static final Set<String> CHANNELS = Set.of("WEB", "WECHAT", "PHONE", "RETAIL", "TMALL", "CCP", "CRC");
    private static final Set<String> INVOICE_TYPES = Set.of("personal", "company");

    private final ObjectMapper mapper;
    private final ObjectReader input;

    CheckoutOrderInputBinding(ObjectMapper mapper) {
        this.mapper = mapper;
        input = mapper.readerFor(JsonNode.class).with(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
                .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS, DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    }

    CheckoutOrderInput bind(String channel, InputStream body) {
        if (channel == null || !CHANNELS.contains(channel)) {
            throw invalidRequest();
        }
        try {
            byte[] bytes = body.readNBytes(MAX_REQUEST_BYTES + 1);
            if (bytes.length > MAX_REQUEST_BYTES) {
                throw invalidRequest();
            }
            JsonNode value = input.readValue(bytes);
            if (value == null || !value.isObject()) {
                throw invalidRequest();
            }
            only(value, Set.of("cartId", "shippingAddress", "draft", "posId", "invoice", "corporateFields"));
            String cartId = text(value, "cartId");
            if (cartId == null || cartId.isBlank() || !cartId.equals(cartId.strip())
                    || cartId.codePointCount(0, cartId.length()) > 32 || cartId.codePoints().anyMatch(Character::isISOControl)) {
                throw invalidRequest();
            }
            var address = object(value, "shippingAddress");
            if (address == null) {
                throw invalidRequest();
            }
            only(address, Set.of("name", "phone", "city", "detail", "boutiqueCode", "pickupLocationRef",
                    "latitude", "longitude", "district", "regionCode"));
            var boundAddress = new CheckoutOrderInput.Address(text(address, "name"), text(address, "phone"),
                    text(address, "city"), text(address, "detail"), text(address, "boutiqueCode"),
                    text(address, "pickupLocationRef"), number(address, "latitude"), number(address, "longitude"),
                    text(address, "district"), text(address, "regionCode"));
            var draft = value.get("draft");
            if (draft != null && !draft.isBoolean()) {
                throw invalidRequest();
            }
            var corporateFields = object(value, "corporateFields");
            return new CheckoutOrderInput(channel, cartId, boundAddress, draft != null && draft.booleanValue(),
                    text(value, "posId"), invoice(object(value, "invoice")),
                    corporateFields == null ? null : normalized(corporateFields, 0).toString());
        } catch (IOException | ArithmeticException failure) {
            throw invalidRequest();
        }
    }

    private static CheckoutOrderInput.Invoice invoice(JsonNode value) {
        if (value == null) {
            return null;
        }
        only(value, Set.of("type", "title"));
        String type = text(value, "type");
        if (type != null && !INVOICE_TYPES.contains(type)) {
            throw invalidRequest();
        }
        return new CheckoutOrderInput.Invoice(type, text(value, "title"));
    }

    private JsonNode normalized(JsonNode value, int depth) {
        if (depth > MAX_NESTING) {
            throw invalidRequest();
        }
        if (value.isObject()) {
            var sorted = new TreeMap<String, JsonNode>();
            value.fields().forEachRemaining(field -> sorted.put(field.getKey(), field.getValue()));
            var object = mapper.createObjectNode();
            sorted.forEach((name, field) -> object.set(name, normalized(field, depth + 1)));
            return object;
        }
        if (value.isArray()) {
            var array = mapper.createArrayNode();
            value.forEach(item -> array.add(normalized(item, depth + 1)));
            return array;
        }
        return value.isNumber() ? DecimalNode.valueOf(value.decimalValue().stripTrailingZeros()) : value;
    }

    private static void only(JsonNode value, Set<String> allowed) {
        value.fieldNames().forEachRemaining(name -> {
            if (!allowed.contains(name)) throw invalidRequest();
        });
    }

    private static JsonNode object(JsonNode parent, String name) {
        var value = parent.get(name);
        if (value != null && !value.isObject()) {
            throw invalidRequest();
        }
        return value;
    }

    private static String text(JsonNode parent, String name) {
        var value = parent.get(name);
        if (value != null && !value.isTextual()) {
            throw invalidRequest();
        }
        return value == null ? null : value.textValue();
    }

    private static BigDecimal number(JsonNode parent, String name) {
        var value = parent.get(name);
        if (value != null && !value.isNumber()) {
            throw invalidRequest();
        }
        return value == null ? null : value.decimalValue().stripTrailingZeros();
    }

    private static DcException invalidRequest() {
        return new DcException(DcErrorCode.INVALID_REQUEST);
    }
}
