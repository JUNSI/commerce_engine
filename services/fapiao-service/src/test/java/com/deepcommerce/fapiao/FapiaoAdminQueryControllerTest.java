package com.deepcommerce.fapiao;

import com.deepcommerce.fapiao.adapter.web.FapiaoAdminQueryController;
import com.deepcommerce.fapiao.application.service.FapiaoService;
import com.deepcommerce.fapiao.domain.entity.Fapiao;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class FapiaoAdminQueryControllerTest {

    @Test
    void queryByOrderNoReturnsLocalRecords() {
        FapiaoService service = mock(FapiaoService.class);
        FapiaoAdminQueryController controller = new FapiaoAdminQueryController(service);
        Fapiao fapiao = new Fapiao();
        fapiao.setFapiaoNo("FAP-001");
        fapiao.setOrderNo("ORD-001");
        when(service.findByOrderNo("ORD-001")).thenReturn(List.of(fapiao));

        var result = controller.query(" ORD-001 ", null);

        assertEquals(1, result.getData().size());
        assertEquals("FAP-001", result.getData().get(0).getFapiaoNo());
        verify(service).findByOrderNo("ORD-001");
        verifyNoMoreInteractions(service);
    }

    @Test
    void queryByFapiaoNoReturnsSingleRecord() {
        FapiaoService service = mock(FapiaoService.class);
        FapiaoAdminQueryController controller = new FapiaoAdminQueryController(service);
        Fapiao fapiao = new Fapiao();
        fapiao.setFapiaoNo("FAP-002");
        when(service.findByFapiaoNo("FAP-002")).thenReturn(fapiao);

        var result = controller.query(null, "FAP-002");

        assertEquals(1, result.getData().size());
        assertEquals("FAP-002", result.getData().get(0).getFapiaoNo());
        verify(service).findByFapiaoNo("FAP-002");
        verifyNoMoreInteractions(service);
    }

    @Test
    void queryRequiresOrderNoOrFapiaoNo() {
        FapiaoService service = mock(FapiaoService.class);
        FapiaoAdminQueryController controller = new FapiaoAdminQueryController(service);

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> controller.query(" ", null));

        assertEquals(400, ex.getStatusCode().value());
        verifyNoInteractions(service);
    }
}
