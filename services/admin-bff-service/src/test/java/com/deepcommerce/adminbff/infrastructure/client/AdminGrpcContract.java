package com.deepcommerce.adminbff.infrastructure.client;

import io.grpc.Channel;
import io.grpc.MethodDescriptor;
import io.grpc.ServerServiceDefinition;
import io.grpc.Status;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.stub.ServerCalls;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

/** Exercise the real blocking stub twice: a receipt followed by an unavailable upstream. */
abstract class AdminGrpcContract<C> {
    final C client;
    private final Function<Channel, ?> blockingStub;

    AdminGrpcContract(C client, Function<Channel, ?> blockingStub) {
        this.client = client;
        this.blockingStub = blockingStub;
    }

    <Q, R, T> void check(MethodDescriptor<Q, R> method, Q request, R reply,
                         Supplier<T> invoke, T expected, T unavailable) throws IOException {
        List<Q> received = new ArrayList<>();
        var service = ServerServiceDefinition.builder(method.getServiceName())
                .addMethod(method, ServerCalls.<Q, R>asyncUnaryCall((message, observer) -> {
                    received.add(message);
                    if (received.size() == 1) {
                        observer.onNext(reply);
                        observer.onCompleted();
                    } else {
                        observer.onError(Status.UNAVAILABLE.asRuntimeException());
                    }
                })).build();
        String name = InProcessServerBuilder.generateName();
        var server = InProcessServerBuilder.forName(name).directExecutor().addService(service).build().start();
        var channel = InProcessChannelBuilder.forName(name).directExecutor().build();
        try {
            var stub = blockingStub.apply(channel);
            ReflectionTestUtils.setField(client, null, stub, stub.getClass());
            assertThat(invoke.get()).as("projected receipt").isEqualTo(expected);
            assertThat(received).as("request on success").containsExactly(request);
            assertThat(invoke.get()).as("no stale receipt on failure").isEqualTo(unavailable);
            assertThat(received).as("one request per invocation").containsExactly(request, request);
        } finally {
            channel.shutdownNow();
            server.shutdownNow();
        }
    }
}
