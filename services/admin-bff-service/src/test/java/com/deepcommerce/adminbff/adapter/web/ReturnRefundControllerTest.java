package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.adminbff.domain.adapter.ReturnRequestRepository;
import com.deepcommerce.adminbff.infrastructure.client.RmaRuntimeClient;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ReturnRefundControllerTest {

    @Test
    void refundIsRejectedWithoutMutatingLocalRefundState() {
        ReturnRequestRepository repository = mock(ReturnRequestRepository.class);
        ReturnRefundController controller = new ReturnRefundController(repository);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> controller.refund(42L));
        assertEquals(501, ex.getStatusCode().value());
        assertTrue(ex.getReason() != null && ex.getReason().contains("P0-23"), ex.getReason());
        assertTrue(ex.getReason().contains("cannot be marked SUCCESS"), ex.getReason());
        verifyNoInteractions(repository);
    }

    @Test
    void closeIsRetiredByDefaultAndNeverMutatesLocalReturnState() {
        ReturnRequestRepository repository = mock(ReturnRequestRepository.class);
        ReturnRefundController controller = new ReturnRefundController(repository);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> controller.close(42L));
        assertEquals(410, ex.getStatusCode().value());
        assertTrue(ex.getReason() != null && ex.getReason().contains("retired"), ex.getReason());
        verifyNoInteractions(repository);
    }

    @Test
    void runtimeRmaDelegatesRefundToCommerceRuntimeInsteadOfLocalMutation() {
        ReturnRequestRepository repository = mock(ReturnRequestRepository.class);
        RmaRuntimeClient client = mock(RmaRuntimeClient.class);
        ReturnRefundController controller = new ReturnRefundController(repository);
        ReflectionTestUtils.setField(controller, "rmaRuntimeClient", client);
        ReflectionTestUtils.setField(controller, "runtimeRmaEnabled", true);
        when(client.refund(42L, null)).thenReturn(Map.of(
            "id", 42, "returnNo", "RMA-42", "status", "REFUNDED", "refundStatus", "SUCCEEDED",
            "refundNo", "PREF-1", "refundAmount", 100));

        var result = controller.refund(42L);
        assertEquals("REFUNDED", result.getData().getStatus());
        assertEquals("SUCCEEDED", result.getData().getRefundStatus());
        verify(client).refund(42L, null);
        verifyNoInteractions(repository);
    }

    @Test
    void runtimeRmaCloseDelegatesToCommerceRuntime() {
        ReturnRequestRepository repository = mock(ReturnRequestRepository.class);
        RmaRuntimeClient client = mock(RmaRuntimeClient.class);
        ReturnRefundController controller = new ReturnRefundController(repository);
        ReflectionTestUtils.setField(controller, "rmaRuntimeClient", client);
        ReflectionTestUtils.setField(controller, "runtimeRmaEnabled", true);
        when(client.close(42L)).thenReturn(Map.of("id", 42, "returnNo", "RMA-42", "status", "CLOSED"));

        var result = controller.close(42L);
        assertEquals("CLOSED", result.getData().getStatus());
        verify(client).close(42L);
        verifyNoInteractions(repository);
    }
}
