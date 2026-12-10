package com.deepcommerce.customer.adapter.grpc;

import com.deepcommerce.customer.domain.entity.Customer;
import com.deepcommerce.customer.domain.repository.CustomerRepository;
import com.deepcommerce.proto.customer.CreateCustomerRequest;
import com.deepcommerce.proto.customer.DeleteCustomerRequest;
import com.deepcommerce.proto.customer.DeleteCustomerResponse;
import com.deepcommerce.proto.customer.GetCustomerByCustomerNoRequest;
import com.deepcommerce.proto.customer.GetCustomerRequest;
import com.deepcommerce.proto.customer.ListCustomersRequest;
import com.deepcommerce.proto.customer.ListCustomersResponse;
import com.deepcommerce.proto.customer.CustomerAdminServiceGrpc;
import com.deepcommerce.proto.customer.UpdateCustomerRequest;
import io.grpc.stub.StreamObserver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.devh.boot.grpc.server.service.GrpcService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.time.format.DateTimeFormatter;
import java.util.List;

@Slf4j
@GrpcService
@RequiredArgsConstructor
public class CustomerAdminGrpcService extends CustomerAdminServiceGrpc.CustomerAdminServiceImplBase {

    private final CustomerRepository customerRepository;
    private static final DateTimeFormatter DTF = DateTimeFormatter.ISO_INSTANT;

    @Override
    public void listCustomers(ListCustomersRequest request, StreamObserver<ListCustomersResponse> responseObserver) {
        try {
            Pageable pr = PageRequest.of(request.getPage(), request.getSize() > 0 ? request.getSize() : 20);
            Page<Customer> page;
            if (!request.getStatus().isEmpty() || !request.getTier().isEmpty()) {
                List<Customer> filtered = customerRepository.findAll().stream()
                        .filter(c -> request.getStatus().isEmpty() || request.getStatus().equals(c.getStatus()))
                        .filter(c -> request.getTier().isEmpty() || request.getTier().equals(c.getTier()))
                        .toList();
                page = toPage(filtered, pr);
            } else {
                page = customerRepository.findAll(pr);
            }
            ListCustomersResponse.Builder builder = ListCustomersResponse.newBuilder()
                    .setTotal((int) page.getTotalElements())
                    .setPage(page.getNumber())
                    .setSize(page.getSize());
            page.getContent().forEach(c -> builder.addCustomers(toProto(c)));
            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to list customers", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void getCustomer(GetCustomerRequest request, StreamObserver<com.deepcommerce.proto.customer.Customer> responseObserver) {
        try {
            Customer customer = customerRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("Customer not found: " + request.getId()));
            responseObserver.onNext(toProto(customer));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to get customer", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void getCustomerByCustomerNo(GetCustomerByCustomerNoRequest request, StreamObserver<com.deepcommerce.proto.customer.Customer> responseObserver) {
        try {
            Customer customer = customerRepository.findByCustomerNo(request.getCustomerNo())
                    .orElseThrow(() -> new RuntimeException("Customer not found: " + request.getCustomerNo()));
            responseObserver.onNext(toProto(customer));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to get customer by customerNo", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void createCustomer(CreateCustomerRequest request, StreamObserver<com.deepcommerce.proto.customer.Customer> responseObserver) {
        try {
            Customer customer = new Customer();
            customer.setCustomerNo(request.getCustomerNo());
            customer.setName(request.getName());
            customer.setMobile(request.getPhone());
            customer.setEmail(request.getEmail());
            customer.setTier(request.getTier());
            customer.setStatus(request.getStatus());
            Customer saved = customerRepository.save(customer);
            responseObserver.onNext(toProto(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to create customer", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void updateCustomer(UpdateCustomerRequest request, StreamObserver<com.deepcommerce.proto.customer.Customer> responseObserver) {
        try {
            Customer customer = customerRepository.findById(request.getId())
                    .orElseThrow(() -> new RuntimeException("Customer not found: " + request.getId()));
            if (!request.getCustomerNo().isEmpty()) customer.setCustomerNo(request.getCustomerNo());
            if (!request.getName().isEmpty()) customer.setName(request.getName());
            if (!request.getPhone().isEmpty()) customer.setMobile(request.getPhone());
            if (!request.getEmail().isEmpty()) customer.setEmail(request.getEmail());
            if (!request.getTier().isEmpty()) customer.setTier(request.getTier());
            if (!request.getStatus().isEmpty()) customer.setStatus(request.getStatus());
            Customer saved = customerRepository.save(customer);
            responseObserver.onNext(toProto(saved));
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to update customer", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void deleteCustomer(DeleteCustomerRequest request, StreamObserver<DeleteCustomerResponse> responseObserver) {
        try {
            customerRepository.deleteById(request.getId());
            responseObserver.onNext(DeleteCustomerResponse.newBuilder().setSuccess(true).build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            log.error("Failed to delete customer", e);
            responseObserver.onError(io.grpc.Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    private com.deepcommerce.proto.customer.Customer toProto(Customer customer) {
        com.deepcommerce.proto.customer.Customer.Builder builder = com.deepcommerce.proto.customer.Customer.newBuilder()
                .setId(customer.getId())
                .setCustomerNo(customer.getCustomerNo() == null ? "" : customer.getCustomerNo())
                .setName(customer.getName() == null ? "" : customer.getName())
                .setPhone(customer.getMobile() == null ? "" : customer.getMobile())
                .setEmail(customer.getEmail() == null ? "" : customer.getEmail())
                .setTier(customer.getTier() == null ? "" : customer.getTier())
                .setStatus(customer.getStatus() == null ? "" : customer.getStatus())
                .setStoreCode("");
        if (customer.getCreatedAt() != null) {
            builder.setCreatedAt(DTF.format(customer.getCreatedAt()));
        }
        if (customer.getUpdatedAt() != null) {
            builder.setUpdatedAt(DTF.format(customer.getUpdatedAt()));
        }
        return builder.build();
    }

    private <T> Page<T> toPage(List<T> list, Pageable pageable) {
        int total = list.size();
        int start = (int) pageable.getOffset();
        int end = Math.min(start + pageable.getPageSize(), total);
        List<T> content = start >= total ? List.of() : list.subList(start, end);
        return new PageImpl<>(content, pageable, total);
    }
}
