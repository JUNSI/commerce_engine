package com.deepcommerce.adminbff.adapter.web;

import com.deepcommerce.adminbff.infrastructure.security.ReviewModeService;
import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import com.deepcommerce.platform.result.Result;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.deepcommerce.platform.trace.TraceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/admin/api/v1/review-mode")
@RequiredArgsConstructor
public class ReviewModeController {

    private final MessageSource messageSource;
    private final ReviewModeService reviewModeService;

    private String msg(String code, Object... args) {
        return messageSource.getMessage(code, args, LocaleContextHolder.getLocale());
    }

    @PostMapping("/activate")
    @RequirePermission("sc:review:activate")
    public Result<Map<String, Object>> activate(@RequestBody Map<String, String> request) {
        UserContext ctx = UserContext.get();
        if (ctx == null || ctx.getUserId() == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, msg("error.auth.required"));
        }
        // Only security or sys_admin can activate
        if (!ctx.hasRole("security") && !ctx.hasRole("sys_admin")) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, msg("error.reviewMode.securityOfficerRequired"));
        }
        String reason = request.get("reason");
        reviewModeService.activate(ctx.getUserId(), reason);
        var status = reviewModeService.getStatus(ctx.getUserId());
        return Result.ok(Map.of(
                "active", status.active(),
                "expiry", status.expiry(),
                "permissions", reviewModeService.reviewModePermissions()
        ), TraceContext.getOrCreate());
    }

    @PostMapping("/revoke")
    @RequirePermission("sc:review:activate")
    public Result<Void> revoke(@RequestParam("targetUserId") String targetUserId) {
        UserContext ctx = UserContext.get();
        if (ctx == null || ctx.getUserId() == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, msg("error.auth.required"));
        }
        // sys_admin can revoke anyone; security can revoke self only
        if (!ctx.hasRole("sys_admin") && !(ctx.hasRole("security") && ctx.getUserId().equals(targetUserId))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, msg("error.reviewMode.revokeDenied"));
        }
        reviewModeService.revoke(targetUserId, ctx.getUserId());
        return Result.ok(TraceContext.getOrCreate());
    }

    @GetMapping("/status")
    @RequirePermission("sc:review:activate")
    public Result<Map<String, Object>> status(@RequestParam(name = "userId", required = false) String userId) {
        UserContext ctx = UserContext.get();
        if (ctx == null || ctx.getUserId() == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, msg("error.auth.required"));
        }
        String target = userId != null ? userId : ctx.getUserId();
        if (!ctx.getUserId().equals(target) && !ctx.hasRole("sys_admin")) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Cannot inspect another user's review mode");
        }
        var status = reviewModeService.getStatus(target);
        var result = new HashMap<String, Object>();
        result.put("active", status.active());
        result.put("expiry", status.expiry());
        result.put("reason", status.reason());
        return Result.ok(result, TraceContext.getOrCreate());
    }
}
