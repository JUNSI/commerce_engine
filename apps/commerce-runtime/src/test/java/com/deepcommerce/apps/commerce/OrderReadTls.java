package com.deepcommerce.apps.commerce;

import com.deepcommerce.proto.order.OrderServiceGrpc;
import io.grpc.*;
import io.grpc.stub.MetadataUtils;
import java.util.concurrent.TimeUnit;
import java.io.File;

public final class OrderReadTls {
    private File certificate;

    public void configure(org.springframework.test.context.DynamicPropertyRegistry registry) throws Exception {
        var dir = java.nio.file.Files.createTempDirectory("ce-order-grpc-").toFile();
        certificate = new File(dir, "localhost.crt");
        var key = new File(dir, "localhost.key");
        dir.deleteOnExit();
        certificate.deleteOnExit();
        key.deleteOnExit();
        var generate = new ProcessBuilder("openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes",
                "-keyout", key.getPath(), "-out", certificate.getPath(), "-days", "1",
                "-subj", "/CN=localhost", "-addext", "subjectAltName=DNS:localhost")
                .redirectError(ProcessBuilder.Redirect.DISCARD).start();
        if (!generate.waitFor(30, TimeUnit.SECONDS) || generate.exitValue() != 0) {
            generate.destroyForcibly();
            throw new IllegalStateException("Could not create test TLS credentials");
        }
        registry.add("ce.commerce.order-read.grpc.certificate", certificate::getAbsolutePath);
        registry.add("ce.commerce.order-read.grpc.private-key", key::getAbsolutePath);
    }

    public ManagedChannel channel(Server grpc) throws Exception {
        var credentials = TlsChannelCredentials.newBuilder().trustManager(certificate).build();
        return Grpc.newChannelBuilderForAddress("localhost", grpc.getPort(), credentials).build();
    }

    public OrderServiceGrpc.OrderServiceBlockingStub client(ManagedChannel channel, String token, String tenant) {
        var metadata = new Metadata();
        if (token != null) metadata.put(Metadata.Key.of("authorization", Metadata.ASCII_STRING_MARSHALLER), token);
        metadata.put(Metadata.Key.of("x-ce-tenant-id", Metadata.ASCII_STRING_MARSHALLER), tenant);
        return OrderServiceGrpc.newBlockingStub(channel)
                .withInterceptors(MetadataUtils.newAttachHeadersInterceptor(metadata)).withDeadlineAfter(10, TimeUnit.SECONDS);
    }

}
