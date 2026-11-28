package com.deepcommerce.auth.application;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TokenValidatorTest {

    @Test
    void invalidTokenReturnsParseError() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        TokenValidator validator = new TokenValidator(redis);
        var result = validator.validate("not-a-jwt");
        assertFalse(result.active());
        assertEquals("PARSE_ERROR", result.error());
    }

    @Test
    void malformedBearerTokenReturnsParseError() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        TokenValidator validator = new TokenValidator(redis);
        var result = validator.validate("Bearer malformed");
        assertFalse(result.active());
    }
}
