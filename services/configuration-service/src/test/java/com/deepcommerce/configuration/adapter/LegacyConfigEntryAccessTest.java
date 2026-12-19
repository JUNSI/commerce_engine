package com.deepcommerce.configuration.adapter;

import com.deepcommerce.configuration.adapter.grpc.ConfigEntryAdminGrpcService;
import com.deepcommerce.configuration.adapter.web.ConfigurationController;
import com.deepcommerce.configuration.application.service.ConfigurationService;
import com.deepcommerce.configuration.domain.repository.ComplianceRuleRepository;
import com.deepcommerce.configuration.domain.repository.FeatureFlagRepository;
import com.deepcommerce.proto.configuration.*;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import org.junit.jupiter.api.Test;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class LegacyConfigEntryAccessTest {
    @Test
    void standaloneHttpCannotChooseOwnershipOrReadByGlobalId() throws Exception {
        var service = new ConfigurationService(mock(FeatureFlagRepository.class), mock(ComplianceRuleRepository.class));
        var mvc = MockMvcBuilders.standaloneSetup(new ConfigurationController(service))
                .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver()).build();
        String path = "/api/v1/configuration/entries";
        mvc.perform(get(path).header("X-Roles", "sys_admin")).andExpect(status().isForbidden());
        mvc.perform(get(path + "/1").header("X-CE-Tenant-Id", "T1")).andExpect(status().isForbidden());
        mvc.perform(post(path).contentType("application/json").content("{\"id\":1,\"scope\":\"TENANT\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void allLegacyRpcsRejectUnscopedRequestsWithoutReturningData() {
        var service = new ConfigEntryAdminGrpcService();
        LegacyConfigEntryAccessTest.<ListConfigEntriesResponse>denied(out -> service.listConfigEntries(
                ListConfigEntriesRequest.newBuilder().setScope("TENANT").build(), out));
        LegacyConfigEntryAccessTest.<ConfigEntry>denied(out -> service.getConfigEntry(
                GetConfigEntryRequest.newBuilder().setId(1).build(), out));
        LegacyConfigEntryAccessTest.<ConfigEntry>denied(out -> service.createConfigEntry(
                CreateConfigEntryRequest.newBuilder().setScope("GROUP").build(), out));
        LegacyConfigEntryAccessTest.<ConfigEntry>denied(out -> service.updateConfigEntry(
                UpdateConfigEntryRequest.newBuilder().setId(1).build(), out));
        LegacyConfigEntryAccessTest.<DeleteConfigEntryResponse>denied(out -> service.deleteConfigEntry(
                DeleteConfigEntryRequest.newBuilder().setId(1).build(), out));
    }

    private static <T> void denied(Consumer<StreamObserver<T>> call) {
        var error = new AtomicReference<Throwable>();
        call.accept(new StreamObserver<>() {
            public void onNext(T result) { fail("Unscoped response"); }
            public void onCompleted() { fail("Unexpected completion"); }
            public void onError(Throwable failure) { assertTrue(error.compareAndSet(null, failure)); }
        });
        assertNotNull(error.get());
        assertEquals(Status.Code.PERMISSION_DENIED, Status.fromThrowable(error.get()).getCode());
    }
}
