package com.deepcommerce.adminbff.infrastructure.client;

import com.deepcommerce.proto.customer.*;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.client.inject.GrpcClient;
import org.springframework.stereotype.Component;

import java.util.List;

@Slf4j
@Component
public class CustomerAdminClient {

    @GrpcClient("customer-service")
    private CustomerAdminServiceGrpc.CustomerAdminServiceBlockingStub customerStub;

    public List<Customer> listCustomers(int page, int size, String status, String tier) {
        try {
            ListCustomersRequest.Builder builder = ListCustomersRequest.newBuilder()
                    .setPage(page)
                    .setSize(size);
            if (status != null) builder.setStatus(status);
            if (tier != null) builder.setTier(tier);
            return customerStub.listCustomers(builder.build()).getCustomersList();
        } catch (Exception e) {
            log.warn("Failed to list customers: {}", e.getMessage());
            return List.of();
        }
    }

    public Customer getCustomer(Long id) {
        try {
            GetCustomerRequest req = GetCustomerRequest.newBuilder().setId(id).build();
            return customerStub.getCustomer(req);
        } catch (Exception e) {
            log.warn("Failed to get customer: {}", e.getMessage());
            return null;
        }
    }

    public Customer getCustomerByCustomerNo(String customerNo) {
        try {
            GetCustomerByCustomerNoRequest req = GetCustomerByCustomerNoRequest.newBuilder().setCustomerNo(customerNo).build();
            return customerStub.getCustomerByCustomerNo(req);
        } catch (Exception e) {
            log.warn("Failed to get customer by customerNo: {}", e.getMessage());
            return null;
        }
    }

    public Customer createCustomer(CreateCustomerRequest req) {
        try {
            return customerStub.createCustomer(req);
        } catch (Exception e) {
            log.warn("Failed to create customer: {}", e.getMessage());
            return null;
        }
    }

    public Customer updateCustomer(UpdateCustomerRequest req) {
        try {
            return customerStub.updateCustomer(req);
        } catch (Exception e) {
            log.warn("Failed to update customer: {}", e.getMessage());
            return null;
        }
    }

    public boolean deleteCustomer(Long id) {
        try {
            DeleteCustomerRequest req = DeleteCustomerRequest.newBuilder().setId(id).build();
            return customerStub.deleteCustomer(req).getSuccess();
        } catch (Exception e) {
            log.warn("Failed to delete customer: {}", e.getMessage());
            return false;
        }
    }
}
