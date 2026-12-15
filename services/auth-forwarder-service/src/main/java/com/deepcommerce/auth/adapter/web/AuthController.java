package com.deepcommerce.auth.adapter.web;

import com.deepcommerce.auth.application.TokenValidator;
import com.deepcommerce.platform.jwt.AdminActiveScope;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/auth")
@RequiredArgsConstructor
public class AuthController {

    private final TokenValidator tokenValidator;

    @PostMapping("/verify")
    public ResponseEntity<Map<String, Object>> verify(@RequestHeader("Authorization") String token) {
        var result = tokenValidator.validate(token);
        if (!result.active()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("active", false, "error", result.error()));
        }
        Map<String, Object> identity = new HashMap<>();
        identity.put("active", true);
        identity.put("sub", result.sub());
        if (result.username() != null) {
            identity.put("username", result.username());
        }
        identity.put("roles", result.roles());
        identity.put("store_scope", result.storeScope());
        identity.put("channel_scope", result.channelScope());
        identity.put("brand_scope", result.brandScope());
        result.activeScope().ifPresent(scope -> identity.put(AdminActiveScope.VERIFIED_FIELD, AdminActiveScope.encode(scope)));
        return ResponseEntity.ok(identity);
    }

    @PostMapping("/introspect")
    public ResponseEntity<Map<String, Object>> introspect(@RequestHeader("Authorization") String token) {
        return verify(token);
    }
}
