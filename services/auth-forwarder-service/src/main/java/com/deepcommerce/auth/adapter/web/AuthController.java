package com.deepcommerce.auth.adapter.web;

import com.deepcommerce.auth.application.TokenValidator;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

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
        return ResponseEntity.ok(Map.of(
                "active", true,
                "sub", result.sub(),
                "username", result.username(),
                "roles", result.roles(),
                "store_scope", result.storeScope(),
                "channel_scope", result.channelScope(),
                "brand_scope", result.brandScope()
        ));
    }

    @PostMapping("/introspect")
    public ResponseEntity<Map<String, Object>> introspect(@RequestHeader("Authorization") String token) {
        return verify(token);
    }
}
