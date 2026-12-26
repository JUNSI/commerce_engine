package com.deepcommerce.apps.commerce.ownership;

import com.deepcommerce.apps.commerce.acceptance.CustomerCheckout;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.proto.order.CreateDraftRequest;
import org.springframework.beans.factory.ObjectProvider;
import com.deepcommerce.proto.order.GetOrderRequest;
import com.deepcommerce.proto.order.OrderResponse;
import com.deepcommerce.proto.order.OrderServiceGrpc;
import io.grpc.*;
import io.grpc.stub.StreamObserver;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

@Configuration(proxyBeanMethods = false)
@Profile("commerce-api")
@ConditionalOnProperty(name = "ce.commerce.order-read.grpc.enabled", havingValue = "true")
class CustomerOrderGrpc {
    private static final Context.Key<Metadata> HEADERS = Context.key("commerce-order-read");

    @Bean(initMethod = "start", destroyMethod = "shutdownNow")
    Server customerOrderServer(CustomerOrderReads reads, ObjectProvider<CustomerCheckout> checkout,
            @Value("${ce.commerce.checkout.grpc.enabled:false}") boolean writes,
            @Value("${ce.commerce.order-read.grpc.port}") int port,
            @Value("${ce.commerce.order-read.grpc.certificate}") File certificate,
            @Value("${ce.commerce.order-read.grpc.private-key}") File key) throws IOException {
        var credentials = TlsServerCredentials.create(certificate, key);
        return Grpc.newServerBuilderForPort(port, credentials)
                .addService(ServerInterceptors.intercept(new Orders(reads, writes ? checkout.getObject() : null), new RequestHeaders())).build();
    }

    private static final class RequestHeaders implements ServerInterceptor {
        @Override
        public <Q, R> ServerCall.Listener<Q> interceptCall(ServerCall<Q, R> call, Metadata headers,
                                                          ServerCallHandler<Q, R> next) {
            return Contexts.interceptCall(Context.current().withValue(HEADERS, headers), call, headers, next);
        }
    }

    private static List<String> values(String name) {
        var headers = HEADERS.get();
        var result = new ArrayList<String>();
        if (headers != null) {
            var values = headers.getAll(Metadata.Key.of(name, Metadata.ASCII_STRING_MARSHALLER));
            if (values != null) values.forEach(result::add);
        }
        return result;
    }

    private static final class Orders extends OrderServiceGrpc.OrderServiceImplBase {
        private final CustomerOrderReads reads;
        private final CustomerCheckout checkout;
        Orders(CustomerOrderReads reads, CustomerCheckout checkout) {
            this.reads = reads;
            this.checkout = checkout;
        }

        private static String single(String name, Status status) {
            var headers = values(name);
            if (headers.size() != 1 || headers.get(0).isBlank() || headers.get(0).contains(",")) {
                throw status.asRuntimeException();
            }
            return headers.get(0);
        }

        @Override
        public void createDraft(CreateDraftRequest request, StreamObserver<OrderResponse> observer) {
            if (checkout == null) {
                observer.onError(Status.UNIMPLEMENTED.asRuntimeException());
                return;
            }
            OrderResponse response;
            try {
                response = checkout.createGrpc(single("authorization", Status.UNAUTHENTICATED),
                        single("x-ce-tenant-id", Status.PERMISSION_DENIED),
                        single("idempotency-key", Status.INVALID_ARGUMENT), request);
            } catch (StatusRuntimeException invalid) {
                observer.onError(invalid.getStatus().getCode().toStatus().asRuntimeException());
                return;
            } catch (DcException failure) {
                var status = switch (failure.getErrorCode()) {
                    case UNAUTHORIZED -> Status.UNAUTHENTICATED;
                    case FORBIDDEN, NOT_FOUND -> Status.PERMISSION_DENIED;
                    case INVALID_REQUEST -> Status.INVALID_ARGUMENT;
                    case CONFLICT, CHECKOUT_REQUOTE_REQUIRED -> Status.FAILED_PRECONDITION;
                    default -> failure.isRetryable() ? Status.UNAVAILABLE : Status.INTERNAL;
                };
                observer.onError(status.asRuntimeException());
                return;
            } catch (RuntimeException failure) {
                observer.onError(Status.INTERNAL.asRuntimeException());
                return;
            }
            observer.onNext(response);
            observer.onCompleted();
        }

        @Override
        public void getOrder(GetOrderRequest request, StreamObserver<OrderResponse> observer) {
            CustomerOrderReads.Detail order;
            try {
                order = reads.read(values("authorization"), values("x-ce-tenant-id"), request.getOrderId());
            } catch (DcException failure) {
                Status status = switch (failure.getErrorCode()) {
                    case INVALID_REQUEST -> Status.INVALID_ARGUMENT;
                    case UNAUTHORIZED -> Status.UNAUTHENTICATED;
                    case FORBIDDEN -> Status.PERMISSION_DENIED;
                    case ORDER_NOT_FOUND -> Status.NOT_FOUND;
                    default -> failure.isRetryable() ? Status.UNAVAILABLE : Status.INTERNAL;
                };
                observer.onError(status.asRuntimeException());
                return;
            } catch (RuntimeException failure) {
                observer.onError(Status.INTERNAL.asRuntimeException());
                return;
            }
            observer.onNext(OrderResponse.newBuilder().setOrderId(order.orderNo()).setOrderNumber(order.orderNo())
                    .setStatus(order.status()).setChannel(order.channel()).build());
            observer.onCompleted();
        }
    }
}
