package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Set;
import java.util.function.Function;

/**
 * ABAC row-level data permission service.
 * Filters data based on user's store/channel scope.
 */
@Slf4j
@Service
public class DataPermissionService {

    public boolean isSysAdmin() {
        UserContext ctx = UserContext.get();
        return ctx != null && ctx.hasRole("sys_admin");
    }

    public boolean canAccessStore(String storeCode) {
        if (isSysAdmin()) return true;
        UserContext ctx = UserContext.get();
        if (ctx == null || storeCode == null) return false;
        Set<String> scope = ctx.getStoreScope();
        return scope == null || scope.isEmpty() || scope.contains(storeCode);
    }

    public boolean canAccessChannel(String channel) {
        if (isSysAdmin()) return true;
        UserContext ctx = UserContext.get();
        if (ctx == null || channel == null) return false;
        Set<String> scope = ctx.getChannelScope();
        return scope == null || scope.isEmpty() || scope.contains(channel);
    }

    public <T> List<T> filterByStore(List<T> data, Function<T, String> storeExtractor) {
        if (isSysAdmin()) return data;
        UserContext ctx = UserContext.get();
        if (ctx == null) return List.of();
        Set<String> scope = ctx.getStoreScope();
        if (scope == null || scope.isEmpty()) {
            // No explicit store restriction in the token matches canAccessStore() semantics: unrestricted.
            return data;
        }
        List<T> filtered = data.stream()
                .filter(item -> {
                    String store = storeExtractor.apply(item);
                    return store == null || scope.contains(store);
                })
                .toList();
        log.debug("Store filter: {} -> {} items", data.size(), filtered.size());
        return filtered;
    }

    public <T> List<T> filterByChannel(List<T> data, Function<T, String> channelExtractor) {
        if (isSysAdmin()) return data;
        UserContext ctx = UserContext.get();
        if (ctx == null) return List.of();
        Set<String> scope = ctx.getChannelScope();
        if (scope == null || scope.isEmpty()) {
            // No explicit channel restriction in the token matches canAccessChannel() semantics: unrestricted.
            return data;
        }
        List<T> filtered = data.stream()
                .filter(item -> {
                    String ch = channelExtractor.apply(item);
                    return ch == null || scope.contains(ch);
                })
                .toList();
        log.debug("Channel filter: {} -> {} items", data.size(), filtered.size());
        return filtered;
    }
}
