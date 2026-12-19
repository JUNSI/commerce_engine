package com.deepcommerce.platform.security.jwt;

public class JwtVerificationException extends Exception {

    private final String code;

    public JwtVerificationException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
