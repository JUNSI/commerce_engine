package com.deepcommerce.contracts;

import com.google.protobuf.ByteString;
import com.google.protobuf.Descriptors;
import com.google.protobuf.DynamicMessage;
import com.google.protobuf.Message;
import com.google.protobuf.UnknownFieldSet;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** Checks the generated public message API against its wire descriptors, including
 * forward-compatible unknown fields. It does not emulate business validation.
 */
class ProtocolWireCompatibilityTest {
    private static final List<String> FILE_CLASSES = List.of(
            "com.deepcommerce.detection.v1.Detection",
            "com.deepcommerce.proto.approval.ApprovalOuterClass",
            "com.deepcommerce.proto.audit.Audit",
            "com.deepcommerce.proto.campaign.CampaignOuterClass",
            "com.deepcommerce.proto.care.Care",
            "com.deepcommerce.proto.cart.Cart",
            "com.deepcommerce.proto.catalog.ProductOuterClass",
            "com.deepcommerce.proto.compliance.Compliance",
            "com.deepcommerce.proto.configuration.Config",
            "com.deepcommerce.proto.customer.CustomerOuterClass",
            "com.deepcommerce.proto.inventory.Inventory",
            "com.deepcommerce.proto.order.Order",
            "com.deepcommerce.proto.payment.PaymentOuterClass",
            "com.deepcommerce.proto.recon.Recon",
            "com.deepcommerce.proto.referential.ReferentialOuterClass",
            "com.deepcommerce.proto.saga.Saga",
            "com.deepcommerce.proto.store.StoreOuterClass",
            "com.deepcommerce.proto.workitem.WorkItemProto");

    private List<Descriptors.Descriptor> messages() throws Exception {
        var descriptors = new ArrayList<Descriptors.Descriptor>();
        for (String name : FILE_CLASSES) {
            var file = (Descriptors.FileDescriptor) Class.forName(name).getMethod("getDescriptor").invoke(null);
            collect(file.getMessageTypes(), descriptors);
        }
        return descriptors;
    }

    private void collect(List<Descriptors.Descriptor> source, List<Descriptors.Descriptor> output) {
        for (var descriptor : source) {
            if (!descriptor.getOptions().getMapEntry()) output.add(descriptor);
            collect(descriptor.getNestedTypes(), output);
        }
    }

    @Test
    void everyDeclaredRpcHasARequestAndResponseDescriptor() throws Exception {
        int services = 0;
        for (String name : FILE_CLASSES) {
            var file = (Descriptors.FileDescriptor) Class.forName(name).getMethod("getDescriptor").invoke(null);
            for (var service : file.getServices()) {
                services++;
                assertFalse(service.getMethods().isEmpty());
                for (var method : service.getMethods()) {
                    assertNotNull(method.getInputType());
                    assertNotNull(method.getOutputType());
                }
            }
        }
        assertEquals(25, services);
        assertFalse(messages().isEmpty(), "The wire compatibility suite must discover actual contracts");
    }

    @TestFactory
    Stream<DynamicTest> generatedMessagesRetainKnownAndUnknownFields() throws Exception {
        return messages().stream().map(descriptor -> DynamicTest.dynamicTest(descriptor.getFullName(), () -> {
            var expected = populated(descriptor, 0);
            var defaultInstance = defaultInstance(descriptor);
            assertEquals(descriptor, defaultInstance.getDescriptorForType());
            var built = defaultInstance.newBuilderForType().mergeFrom(expected).build();
            assertEquals(expected, DynamicMessage.parseFrom(descriptor, built.toByteArray()));
            assertEquals(defaultInstance, defaultInstance.getParserForType().parseFrom(new byte[0]));

            var future = UnknownFieldSet.newBuilder().addField(65000,
                    UnknownFieldSet.Field.newBuilder().addVarint(123456789L).build()).build();
            assertNull(descriptor.findFieldByNumber(65000));
            var withFuture = expected.toBuilder().setUnknownFields(future).build();
            Message parsed = defaultInstance.getParserForType().parseFrom(withFuture.toByteArray());
            assertEquals(future, parsed.getUnknownFields());
            assertEquals(withFuture, DynamicMessage.parseFrom(descriptor, parsed.toByteArray()));
            assertEquals(expected, DynamicMessage.parseFrom(descriptor,
                    parsed.toBuilder().setUnknownFields(UnknownFieldSet.getDefaultInstance()).build().toByteArray()));
        }));
    }

    private Message defaultInstance(Descriptors.Descriptor descriptor) throws Exception {
        String nestedName = descriptor.getName();
        for (var parent = descriptor.getContainingType(); parent != null; parent = parent.getContainingType()) {
            nestedName = parent.getName() + "$" + nestedName;
        }
        var file = descriptor.getFile();
        String javaPackage = file.getOptions().getJavaPackage();
        // Single-file Java bindings nest messages inside the file class.
        if (!file.getOptions().getJavaMultipleFiles()) {
            String outer = FILE_CLASSES.stream().filter(name -> name.startsWith(javaPackage + ".")).findFirst().orElseThrow();
            nestedName = outer.substring(javaPackage.length() + 1) + "$" + nestedName;
        }
        return (Message) Class.forName(javaPackage + "." + nestedName).getMethod("getDefaultInstance").invoke(null);
    }

    private DynamicMessage populated(Descriptors.Descriptor descriptor, int depth) {
        var builder = DynamicMessage.newBuilder(descriptor);
        if (depth > 4) return builder.build();
        for (var field : descriptor.getFields()) {
            Object value = switch (field.getJavaType()) {
                case INT -> 17;
                case LONG -> 123456789L;
                case FLOAT -> 1.25f;
                case DOUBLE -> 1234.56d;
                case BOOLEAN -> true;
                case STRING -> "wire-fixture-测试-" + field.getName();
                case BYTE_STRING -> ByteString.copyFromUtf8("wire-fixture-bytes");
                case ENUM -> field.getEnumType().getValues().get(field.getEnumType().getValues().size() - 1);
                case MESSAGE -> populated(field.getMessageType(), depth + 1);
            };
            if (field.isRepeated()) builder.addRepeatedField(field, value);
            else builder.setField(field, value);
        }
        return builder.build();
    }
}
