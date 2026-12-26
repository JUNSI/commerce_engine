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

    public boolean canAccessSellingEntity(String sellingEntityId) {
        if (isSysAdmin()) return true;
        UserContext ctx = UserContext.get();
        if (ctx == null || sellingEntityId == null) return false;
        Set<String> scope = ctx.getSellingEntityScope();
        return scope == null || scope.isEmpty() || scope.contains(sellingEntityId);
    }

    public boolean canAccessRegion(String region) {
        if (isSysAdmin()) return true;
        UserContext ctx = UserContext.get();
        if (ctx == null || region == null) return false;
        Set<String> scope = ctx.getRegionScope();
        return scope == null || scope.isEmpty() || scope.contains(region);
    }

    /**
     * Field-level authorization for sensitive attributes. When a token carries a non-empty
     * field_scope allow-list, only listed fields may be returned in cleartext; the masker
     * still redacts PII for responses. Empty scope keeps backward-compatible behavior.
     */
    public boolean canViewField(String fieldName) {
        if (isSysAdmin()) return true;
        UserContext ctx = UserContext.get();
        if (ctx == null || fieldName == null) return false;
        Set<String> scope = ctx.getFieldScope();
        return scope == null || scope.isEmpty() || scope.contains("*") || scope.contains(fieldName);
    }

    public boolean canAccessChannel(String channel) {
        if (isSysAdmin()) return true;
        UserContext ctx = UserContext.get();
        if (ctx == null || channel == null) return false;
        Set<String> scope = ctx.getChannelScope();
        return scope == null || scope.isEmpty() || scope.contains(channel);
    }

    public <T> List<T> filterBySellingEntity(List<T> data, Function<T, String> entityExtractor) {
        if (isSysAdmin()) return data;
        UserContext ctx = UserContext.get();
        if (ctx == null) return List.of();
        Set<String> scope = ctx.getSellingEntityScope();
        if (scope == null || scope.isEmpty()) return data;
        return data.stream()
            .filter(item -> {
                String entity = entityExtractor.apply(item);
                return entity == null || scope.contains(entity);
            })
            .toList();
    }

    public <T> List<T> filterByRegion(List<T> data, Function<T, String> regionExtractor) {
        if (isSysAdmin()) return data;
        UserContext ctx = UserContext.get();
        if (ctx == null) return List.of();
        Set<String> scope = ctx.getRegionScope();
        if (scope == null || scope.isEmpty()) return data;
        return data.stream()
            .filter(item -> {
                String region = regionExtractor.apply(item);
                return region == null || scope.contains(region);
            })
            .toList();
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
