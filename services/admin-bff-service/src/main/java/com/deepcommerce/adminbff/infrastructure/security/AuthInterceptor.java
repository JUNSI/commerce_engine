package com.deepcommerce.adminbff.infrastructure.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.AsyncHandlerInterceptor;

import java.time.format.DateTimeParseException;

@Component
@RequiredArgsConstructor
public class AuthInterceptor implements AsyncHandlerInterceptor {
    private final VerifiedAdminIdentityClient identities;
    private final ReviewModeService reviewMode;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        UserContext.clear();
        var headers = request.getHeaders(HttpHeaders.AUTHORIZATION);
        String authorization = headers.hasMoreElements() ? headers.nextElement() : null;
        if (headers.hasMoreElements() || (authorization != null && authorization.contains(","))) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Ambiguous authorization");
        }
        var caller = identities.authenticate(authorization);
        if (caller.hasRole("security") || caller.hasRole("sys_admin")) {
            try {
                var status = reviewMode.getStatus(caller.getUserId());
                caller.setReviewMode(status.active());
                caller.setReviewModeExpiry(status.expiry());
            } catch (DataAccessException | DateTimeParseException e) {
                // Review privileges require current server-side state. Base roles remain verified.
                caller.setReviewMode(false);
            }
        }
        UserContext.set(caller);
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        UserContext.clear();
    }

    @Override
    public void afterConcurrentHandlingStarted(HttpServletRequest request, HttpServletResponse response, Object handler) {
        UserContext.clear();
    }
}
