package com.deepcommerce.customer;

import com.deepcommerce.customer.application.service.CustomerService;
import com.deepcommerce.customer.domain.repository.CustomerPiiRepository;
import com.deepcommerce.customer.infrastructure.encrypt.PiiEncryptor;
import com.deepcommerce.customer.infrastructure.vault.PiiVaultService;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.outbox.OutboxEvent;
import com.deepcommerce.platform.outbox.OutboxEventRepository;
import com.deepcommerce.platform.trace.TraceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest
@ActiveProfiles("test")
class CustomerApplicationTests {
    @DynamicPropertySource
    static void isolatedKey(DynamicPropertyRegistry registry) {
        byte[] bytes = new byte[24];
        new SecureRandom().nextBytes(bytes);
        String key = Base64.getEncoder().encodeToString(bytes);
        registry.add("pii.encrypt.key", () -> key);
    }

    @Autowired CustomerService customers;
    @Autowired CustomerPiiRepository records;
    @Autowired PiiEncryptor encryptor;
    @Autowired PiiVaultService vault;
    @Autowired OutboxEventRepository outbox;

    @AfterEach
    void clearTrace() {
        TraceContext.clear();
    }

    @Test
    void contextLoads() {
        String email = "profile@example.invalid";
        String encrypted = encryptor.encrypt(email);
        assertThat(encrypted).isNotBlank().isNotEqualTo(email);
        assertThat(encryptor.decrypt(encrypted)).isEqualTo(email);
    }

    @Test
    void refusesToInitializeWithBlankKey() {
        new ApplicationContextRunner().withUserConfiguration(PiiEncryptor.class)
                .withPropertyValues("pii.encrypt.key=")
                .run(context -> assertThat(context.getStartupFailure())
                        .hasRootCauseInstanceOf(IllegalStateException.class)
                        .hasStackTraceContaining("pii.encrypt.key"));
    }

    @Test
    void registrationLinksThePiiRecordAndReturnsAMaskedProfile() {
        String email = "customer@example.invalid";
        String phone = "00000001234";
        var customer = customers.createCustomer(email, phone, null, "Test User", null,
                List.of(Map.of("label", "test", "name", "Recipient", "phone", phone,
                        "city", "Test City", "detail", "Test street", "isDefault", true)),
                List.of(Map.of("type", "test", "granted", false, "channel", "WEB")));

        var record = records.findByCustomerId(customer.getId()).orElseThrow();
        assertThat(record.getCustomerNo()).isEqualTo(customer.getCustomerNo());
        assertThat(encryptor.decrypt(record.getEmailEncrypted())).isEqualTo(email);
        assertThat(encryptor.decrypt(record.getMobileEncrypted())).isEqualTo(phone);
        assertThat(encryptor.decrypt(record.getNameEncrypted())).isEqualTo("Test User");
        assertThat(vault.retrieve(record.getVaultRef())).isEqualTo(record.getEmailEncrypted());

        var profile = customers.getProfile(customer.getId());
        assertThat(profile.customerId()).isEqualTo(customer.getCustomerNo());
        assertThat(profile.name()).isEqualTo("T**");
        assertThat(profile.phone()).isEqualTo("000****1234");
        assertThat(profile.addresses()).singleElement().satisfies(address ->
                assertThat(address).containsEntry("phone", "000****1234").containsEntry("isDefault", true));
        assertThat(profile.consents()).singleElement().satisfies(consent ->
                assertThat(consent).containsEntry("granted", false).containsEntry("channel", "WEB"));
        assertThat(outbox.findAll()).filteredOn(e -> customer.getCustomerNo().equals(e.getAggregateId()))
                .extracting(OutboxEvent::getEventType).containsExactly("customer.registered.v1");
    }

    @Test
    void conflictingUpdateLeavesTheCommittedProfileAndEventCountUnchanged() {
        var customer = customers.createLightCustomer("light@example.invalid", "00000005678", null);
        int version = Math.toIntExact(customer.getVersion());
        customers.updateCustomer(customer.getId(), version, Map.of(
                "preferredLanguage", "en", "tags", List.of("first", "second")));

        var failure = assertThrows(DcException.class, () -> customers.updateCustomer(
                customer.getId(), version, Map.of("preferredLanguage", "fr")));
        assertThat(failure.getErrorCode()).isEqualTo(DcErrorCode.CONFLICT);
        var profile = customers.getProfile(customer.getId());
        assertThat(profile.preferredLanguage()).isEqualTo("en");
        assertThat(profile.tags()).containsExactly("first", "second");
        assertThat(outbox.findAll()).filteredOn(e -> customer.getCustomerNo().equals(e.getAggregateId()))
                .extracting(OutboxEvent::getEventType)
                .containsExactlyInAnyOrder("customer.registered.v1", "customer.profile.updated.v1");
    }
}
