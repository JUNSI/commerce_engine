package com.deepcommerce.adminbff.infrastructure.client;

import com.deepcommerce.proto.customer.*;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

class CustomerAdminGrpcTest extends AdminGrpcContract<CustomerAdminClient> {
    CustomerAdminGrpcTest() {
        super(new CustomerAdminClient(), CustomerAdminServiceGrpc::newBlockingStub);
    }

    @Test
    void listCustomers() throws IOException {
        var request = ListCustomersRequest.newBuilder().setPage(3).setSize(17).setStatus("OPEN")
                .setTier("tier-31").build();
        var first = Customer.newBuilder().setId(431L).build();
        var second = Customer.newBuilder().setId(207L).build();
        var reply = ListCustomersResponse.newBuilder()
                .addCustomers(first).addCustomers(second).build();
        check(CustomerAdminServiceGrpc.getListCustomersMethod(), request, reply,
                () -> client.listCustomers(3, 17, "OPEN", "tier-31"),
                List.of(first, second), List.of());
    }

    @Test
    void getCustomer() throws IOException {
        var request = GetCustomerRequest.newBuilder().setId(431L).build();
        var reply = Customer.newBuilder().setId(431L).build();
        check(CustomerAdminServiceGrpc.getGetCustomerMethod(), request, reply,
                () -> client.getCustomer(431L),
                reply, null);
    }

    @Test
    void getCustomerByCustomerNo() throws IOException {
        var request = GetCustomerByCustomerNoRequest.newBuilder().setCustomerNo("customer-no-31").build();
        var reply = Customer.newBuilder().setId(431L).build();
        check(CustomerAdminServiceGrpc.getGetCustomerByCustomerNoMethod(), request, reply,
                () -> client.getCustomerByCustomerNo("customer-no-31"),
                reply, null);
    }

    @Test
    void createCustomer() throws IOException {
        var request = CreateCustomerRequest.newBuilder().setCustomerNo("customer-no-31")
                .setName("name-31").setPhone("phone-31").setEmail("email-31").build();
        var reply = Customer.newBuilder().setId(431L).build();
        check(CustomerAdminServiceGrpc.getCreateCustomerMethod(), request, reply,
                () -> client.createCustomer(request),
                reply, null);
    }

    @Test
    void updateCustomer() throws IOException {
        var request = UpdateCustomerRequest.newBuilder().setId(431L).setCustomerNo("customer-no-31")
                .setName("name-31").setPhone("phone-31").build();
        var reply = Customer.newBuilder().setId(431L).build();
        check(CustomerAdminServiceGrpc.getUpdateCustomerMethod(), request, reply,
                () -> client.updateCustomer(request),
                reply, null);
    }

    @Test
    void deleteCustomer() throws IOException {
        var request = DeleteCustomerRequest.newBuilder().setId(431L).build();
        var reply = DeleteCustomerResponse.newBuilder().setSuccess(true).build();
        check(CustomerAdminServiceGrpc.getDeleteCustomerMethod(), request, reply,
                () -> client.deleteCustomer(431L),
                true, false);
    }
}
