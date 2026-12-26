package com.deepcommerce.apps.commerce.acceptance;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Kind;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.WriteOperation;
import com.deepcommerce.platform.ownership.TransactionScope.TenantId;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.proto.order.CreateDraftRequest;
import com.deepcommerce.proto.order.OrderResponse;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.Map;

/** Both transports must present the same grant and hash the same normalized request. */
@Service
@Profile("commerce-api")
@ConditionalOnProperty(name = "ce.commerce.checkout.enabled", havingValue = "true")
public class CustomerCheckout {
    private final ObjectMapper mapper;
    private final CommerceIdentityVerifier identities;
    private final CheckoutAdmissionAuthority authority;
    private final CheckoutOrderInputBinding binding;
    private final QuotedOrderWrites drafts;

    CustomerCheckout(CommerceIdentityVerifier identities, CheckoutAdmissionAuthority authority,
                          CheckoutOrderInputBinding binding, QuotedOrderWrites drafts, ObjectMapper mapper) {
        this.mapper = mapper;
        this.identities = identities;
        this.authority = authority;
        this.binding = binding;
        this.drafts = drafts;
    }

    QuotedOrderWrites.Accepted create(String token, String tenantId, String key, String channel,
                                      InputStream body, String claimedCustomer) {
        TenantId tenant;
        try {
            tenant = new TenantId(tenantId);
        } catch (IllegalArgumentException invalid) {
            throw new DcException(DcErrorCode.FORBIDDEN);
        }
        var caller = identities.authenticate(token, tenant, Kind.CUSTOMER);
        var input = binding.bind(channel, body);
        var selected = authority.authorize(caller, input);
        if (selected == null || !tenant.value().equals(selected.scope().getTenantId())) {
            throw new DcException(DcErrorCode.FORBIDDEN);
        }
        var access = identities.authorizeWrite(token, tenant, Kind.CUSTOMER, WriteOperation.ORDER_WRITE, selected.scope());
        if (!access.caller().issuer().equals(caller.issuer()) || !access.caller().subject().equals(caller.subject())) {
            throw new DcException(DcErrorCode.FORBIDDEN);
        }
        if (claimedCustomer != null && !claimedCustomer.isEmpty()
                && (access.customerId().isEmpty() || !Long.toString(access.customerId().getAsLong()).equals(claimedCustomer))) {
            throw new DcException(DcErrorCode.FORBIDDEN);
        }
        return drafts.accept(access, selected.cartId(), selected.quoteId(), key, input);
    }

    public OrderResponse createGrpc(String token, String tenant, String key, CreateDraftRequest request) {
        if (request.getShippingAddress().isBlank() || !request.getUnknownFields().asMap().isEmpty()) {
            throw new DcException(DcErrorCode.INVALID_REQUEST);
        }
        try {
            byte[] body = mapper.writeValueAsBytes(Map.of("cartId", request.getCartId(), "draft", request.getDraft(),
                    "shippingAddress", Map.of("detail", request.getShippingAddress())));
            var accepted = create(token, tenant, key, request.getChannel(), new ByteArrayInputStream(body),
                    request.getCustomerId());
            // GetOrder uses the original business number for its order_id selector.
            return OrderResponse.newBuilder().setOrderId(accepted.reference()).setOrderNumber(accepted.reference())
                    .setStatus(accepted.status()).setChannel(request.getChannel()).setTotalAmount(accepted.total())
                    .setCurrency(accepted.currency()).build();
        } catch (JsonProcessingException malformed) {
            throw new DcException(DcErrorCode.INVALID_REQUEST);
        }
    }
}
