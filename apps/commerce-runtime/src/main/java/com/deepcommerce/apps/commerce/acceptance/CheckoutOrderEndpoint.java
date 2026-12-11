package com.deepcommerce.apps.commerce.acceptance;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/orders")
@Profile("commerce-api")
@RequiredArgsConstructor
public class CheckoutOrderEndpoint {

    private final CommerceIdentityVerifier identities;

    @PostMapping
    public ResponseEntity<String> create(@RequestHeader("Authorization") String authorization) {
        var caller = identities.authenticateService(authorization);
        return ResponseEntity.status(HttpStatus.CREATED).body("Order created for tenant: " + caller.tenant());
    }
}
