package com.deepcommerce.adminbff.infrastructure.client;

import com.deepcommerce.proto.configuration.ConfigEntryAdminServiceGrpc;
import io.grpc.Status;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ConfigEntryAdminClientTest {
    @Test
    void authorizationAndTransportErrorsDoNotBecomeEmptyOrSuccessfulResponses() {
        var stub = mock(ConfigEntryAdminServiceGrpc.ConfigEntryAdminServiceBlockingStub.class);
        var client = new ConfigEntryAdminClient();
        ReflectionTestUtils.setField(client, "configEntryStub", stub);
        when(stub.listConfigEntries(any())).thenThrow(Status.PERMISSION_DENIED.withDescription("private").asRuntimeException());
        when(stub.deleteConfigEntry(any())).thenThrow(Status.UNAVAILABLE.asRuntimeException());
        var denied = assertThrows(ResponseStatusException.class, () -> client.listConfigEntries(0, 20, null));
        assertEquals(403, denied.getStatusCode().value());
        assertFalse(denied.getMessage().contains("private"));
        assertEquals(503, assertThrows(ResponseStatusException.class,
                () -> client.deleteConfigEntry(1L)).getStatusCode().value());
    }
}
