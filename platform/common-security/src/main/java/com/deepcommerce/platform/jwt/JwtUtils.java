package com.deepcommerce.platform.jwt;

import com.nimbusds.jwt.SignedJWT;
import lombok.extern.slf4j.Slf4j;

import java.text.ParseException;

@Slf4j
public class JwtUtils {
    public static String extractSubject(String token) {
        try {
            SignedJWT jwt = SignedJWT.parse(token);
            return jwt.getJWTClaimsSet().getSubject();
        } catch (ParseException e) {
            log.error("Failed to parse JWT", e);
            return null;
        }
    }
}
