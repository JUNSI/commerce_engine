package com.deepcommerce.customer.application.service;

import com.deepcommerce.customer.adapter.amqp.CustomerEventPublisher;
import com.deepcommerce.customer.application.dto.ProfileDto;
import com.deepcommerce.customer.domain.entity.*;
import com.deepcommerce.customer.domain.repository.*;
import com.deepcommerce.customer.infrastructure.encrypt.PiiEncryptor;
import com.deepcommerce.customer.infrastructure.vault.PiiVaultService;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CustomerService {
    private final CustomerRepository customerRepository;
    private final CustomerAddressRepository addressRepository;
    private final CustomerConsentRepository consentRepository;
    private final SocialBindingRepository bindingRepository;
    private final CustomerPiiRepository piiRepository;
    private final PiiEncryptor piiEncryptor;
    private final PiiVaultService vaultService;
    private final CustomerEventPublisher eventPublisher;

    public Customer findById(Long id) {
        return customerRepository.findById(id)
                .orElseThrow(() -> new DcException(DcErrorCode.NOT_FOUND, "Customer not found: " + id));
    }

    @Transactional
    public Customer createCustomer(String email, String mobile, String password,
                                    String name, String tier, List<Map<String, Object>> addresses,
                                    List<Map<String, Object>> consents) {
        Customer customer = new Customer();
        customer.setCustomerNo("CUST" + UUID.randomUUID().toString().replace("-", "").substring(0, 14).toUpperCase());
        customer.setEmail(email);
        customer.setEmailEncrypted(piiEncryptor.encrypt(email));
        customer.setMobile(mobile);
        customer.setMobileEncrypted(piiEncryptor.encrypt(mobile));
        customer.setPasswordHash(password != null ? hashPassword(password) : null);
        customer.setName(name);
        customer.setTier(tier != null ? tier : "STANDARD");
        customer.setStatus("ACTIVE");
        customer.setPreferredLanguage("zh-CN");
        Customer saved = customerRepository.save(customer);
        eventPublisher.publishCustomerRegistered(saved.getCustomerNo(), email, saved.getTier());

        // Dual-write PII record
        writePiiRecord(saved);

        if (addresses != null) {
            for (Map<String, Object> addr : addresses) {
                saved.getAddresses().add(buildAddress(saved, addr));
            }
        }
        if (consents != null) {
            for (Map<String, Object> c : consents) {
                saved.getConsents().add(buildConsent(saved, c));
            }
        }
        return saved;
    }

    @Transactional
    public Customer createLightCustomer(String email, String mobile, List<Map<String, Object>> consents) {
        Customer customer = new Customer();
        customer.setCustomerNo("CUST" + UUID.randomUUID().toString().replace("-", "").substring(0, 14).toUpperCase());
        customer.setEmail(email);
        customer.setEmailEncrypted(piiEncryptor.encrypt(email));
        customer.setMobile(mobile);
        customer.setMobileEncrypted(piiEncryptor.encrypt(mobile));
        customer.setTier("STANDARD");
        customer.setStatus("ACTIVE");
        Customer saved = customerRepository.save(customer);
        eventPublisher.publishCustomerRegistered(saved.getCustomerNo(), email, saved.getTier());

        // Dual-write PII record
        writePiiRecord(saved);

        if (consents != null) {
            for (Map<String, Object> c : consents) {
                saved.getConsents().add(buildConsent(saved, c));
            }
        }
        return saved;
    }

    @Transactional
    public Customer updateCustomer(Long id, int version, Map<String, Object> updates) {
        Customer customer = findById(id);
        if (customer.getVersion() != null && !customer.getVersion().equals((long) version)) {
            throw new DcException(DcErrorCode.CONFLICT, "Customer version conflict");
        }
        if (updates.containsKey("name")) {
            customer.setName((String) updates.get("name"));
        }
        if (updates.containsKey("tier")) {
            customer.setTier((String) updates.get("tier"));
        }
        if (updates.containsKey("gender")) {
            customer.setGender((String) updates.get("gender"));
        }
        if (updates.containsKey("preferredLanguage")) {
            customer.setPreferredLanguage((String) updates.get("preferredLanguage"));
        }
        if (updates.containsKey("tags")) {
            @SuppressWarnings("unchecked")
            List<String> tags = (List<String>) updates.get("tags");
            customer.setTags(String.join(",", tags));
        }
        if (updates.containsKey("consents")) {
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> consentList = (List<Map<String, Object>>) updates.get("consents");
            customer.getConsents().clear();
            for (Map<String, Object> c : consentList) {
                customer.getConsents().add(buildConsent(customer, c));
            }
        }
        Customer saved = customerRepository.save(customer);
        eventPublisher.publishCustomerProfileUpdated(saved.getCustomerNo(), String.join(",", updates.keySet()));

        // Re-sync PII if sensitive fields changed
        if (updates.containsKey("email") || updates.containsKey("mobile") || updates.containsKey("name")) {
            writePiiRecord(saved);
        }
        return saved;
    }

    public ProfileDto getProfile(Long id) {
        Customer customer = findById(id);
        List<Map<String, Object>> consentDtos = customer.getConsents().stream()
                .map(c -> Map.<String, Object>of("type", c.getType(), "granted", c.getGranted(), "channel", c.getChannel()))
                .toList();
        List<Map<String, Object>> addressDtos = customer.getAddresses().stream()
                .map(a -> Map.<String, Object>of(
                        "label", a.getLabel(), "name", a.getName(), "phone", piiEncryptor.maskPhone(a.getPhone()),
                        "city", a.getCity(), "detail", a.getDetail(), "isDefault", a.getIsDefault()))
                .toList();
        List<Map<String, Object>> bindingDtos = customer.getSocialBindings().stream()
                .map(b -> Map.<String, Object>of("channel", b.getChannel(), "boundAt", b.getBoundAt() != null ? b.getBoundAt().toString() : null))
                .toList();

        return new ProfileDto(
                customer.getCustomerNo(),
                piiEncryptor.maskName(customer.getName()),
                piiEncryptor.maskPhone(customer.getMobile()),
                customer.getTier(),
                customer.getTags() != null ? Arrays.asList(customer.getTags().split(",")) : List.of(),
                customer.getGender(),
                customer.getPreferredLanguage(),
                consentDtos,
                addressDtos,
                bindingDtos
        );
    }

    public List<CustomerAddress> getAddresses(Long customerId) {
        return addressRepository.findByCustomerId(customerId);
    }

    public List<Customer> searchCustomers(String q, int limit) {
        Pageable pageable = PageRequest.of(0, limit);
        return customerRepository.searchByKeyword(q, pageable);
    }

    public org.springframework.data.domain.Page<Customer> listCustomers(org.springframework.data.domain.Pageable pageable) {
        return customerRepository.findAll(pageable);
    }

    @Transactional
    public SocialBinding createBinding(Long customerId, String channel, String externalId) {
        Customer customer = findById(customerId);
        SocialBinding binding = new SocialBinding();
        binding.setCustomer(customer);
        binding.setChannel(channel);
        binding.setExternalId(externalId);
        binding.setBoundAt(Instant.now());
        SocialBinding saved = bindingRepository.save(binding);
        eventPublisher.publishCustomerBound(customer.getCustomerNo(), channel, externalId);
        return saved;
    }

    @Transactional
    public void deleteBinding(Long bindingId) {
        bindingRepository.deleteById(bindingId);
    }

    private CustomerAddress buildAddress(Customer customer, Map<String, Object> data) {
        CustomerAddress addr = new CustomerAddress();
        addr.setCustomer(customer);
        addr.setLabel((String) data.get("label"));
        addr.setName((String) data.get("name"));
        addr.setPhone((String) data.get("phone"));
        addr.setLocalFirstName((String) data.get("localFirstName"));
        addr.setLocalLastName((String) data.get("localLastName"));
        addr.setDistrict((String) data.get("district"));
        addr.setRegionCode((String) data.get("regionCode"));
        addr.setCity((String) data.get("city"));
        addr.setDetail((String) data.get("detail"));
        addr.setLatitude(data.get("latitude") != null ? ((Number) data.get("latitude")).doubleValue() : null);
        addr.setLongitude(data.get("longitude") != null ? ((Number) data.get("longitude")).doubleValue() : null);
        addr.setBoutiqueCode((String) data.get("boutiqueCode"));
        addr.setPickupLocationRef((String) data.get("pickupLocationRef"));
        addr.setIsDefault(Boolean.TRUE.equals(data.get("isDefault")));
        return addr;
    }

    private CustomerConsent buildConsent(Customer customer, Map<String, Object> data) {
        CustomerConsent consent = new CustomerConsent();
        consent.setCustomer(customer);
        consent.setType((String) data.get("type"));
        consent.setGranted(Boolean.TRUE.equals(data.get("granted")));
        consent.setChannel((String) data.get("channel"));
        consent.setGrantedAt(Instant.now());
        return consent;
    }

    private String hashPassword(String password) {
        return Base64.getEncoder().encodeToString(password.getBytes());
    }

    private void writePiiRecord(Customer customer) {
        try {
            CustomerPiiRecord record = piiRepository.findByCustomerId(customer.getId()).orElse(new CustomerPiiRecord());
            record.setCustomerId(customer.getId());
            record.setCustomerNo(customer.getCustomerNo());

            if (customer.getEmail() != null) {
                record.setEmailHash(sha256(customer.getEmail().toLowerCase()));
                record.setEmailEncrypted(piiEncryptor.encrypt(customer.getEmail()));
            }
            if (customer.getMobile() != null) {
                record.setMobileHash(sha256(customer.getMobile()));
                record.setMobileEncrypted(piiEncryptor.encrypt(customer.getMobile()));
            }
            if (customer.getName() != null) {
                record.setNameEncrypted(piiEncryptor.encrypt(customer.getName()));
            }

            // Store encrypted email in vault and keep a reference
            if (record.getEmailEncrypted() != null) {
                record.setVaultRef(vaultService.store(record.getEmailEncrypted()));
            }

            record.setRetentionUntil(LocalDateTime.now().plusYears(7)); // GDPR retention policy
            record.setConsentVersion("v1.0");
            piiRepository.save(record);
            log.debug("Dual-wrote PII record for customer {}", customer.getCustomerNo());
        } catch (Exception e) {
            log.error("Failed to dual-write PII record for customer {}", customer.getCustomerNo(), e);
        }
    }

    private String sha256(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : hash) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException("SHA-256 not available", e);
        }
    }
}
