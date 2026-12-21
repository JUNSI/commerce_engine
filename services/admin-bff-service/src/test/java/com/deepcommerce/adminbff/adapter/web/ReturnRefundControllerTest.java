package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.adminbff.domain.adapter.ReturnRequestRepository;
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
}
