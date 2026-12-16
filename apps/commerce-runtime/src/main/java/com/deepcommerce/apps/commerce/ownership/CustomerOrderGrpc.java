package com.deepcommerce.apps.commerce.ownership;

import com.deepcommerce.platform.error.DcException;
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
    Server customerOrderServer(CustomerOrderReads reads,
            @Value("${ce.commerce.order-read.grpc.port}") int port,
            @Value("${ce.commerce.order-read.grpc.certificate}") File certificate,
            @Value("${ce.commerce.order-read.grpc.private-key}") File key) throws IOException {
        var credentials = TlsServerCredentials.create(certificate, key);
        return Grpc.newServerBuilderForPort(port, credentials)
                .addService(ServerInterceptors.intercept(new Orders(reads), new RequestHeaders())).build();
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
        Orders(CustomerOrderReads reads) { this.reads = reads; }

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
