package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Set;
import java.util.function.Function;

/**
 * ABAC row-level data permission service.
 * Filters data based on user's store/channel scope.
 */
@Service
public class DataPermissionService {

    public boolean canAccessStore(String storeCode) {
        return contains(currentScope(UserContext::getStoreScope), storeCode);
    }

    public boolean canAccessChannel(String channel) {
        return contains(currentScope(UserContext::getChannelScope), channel);
    }

    public <T> List<T> filterByStore(List<T> data, Function<T, String> storeExtractor) {
        return filter(data, storeExtractor, currentScope(UserContext::getStoreScope));
    }

    public <T> List<T> filterByChannel(List<T> data, Function<T, String> channelExtractor) {
        return filter(data, channelExtractor, currentScope(UserContext::getChannelScope));
    }

    private static Set<String> currentScope(Function<UserContext, Set<String>> accessor) {
        UserContext context = UserContext.get();
        if (context == null || context.getUserId() == null || context.getUserId().isBlank()) {
            return null;
        }
        return accessor.apply(context);
    }

    private static boolean contains(Set<String> scope, String value) {
        return scope != null && value != null && !value.isBlank() && scope.contains(value);
    }

    private static <T> List<T> filter(List<T> data, Function<T, String> extractor, Set<String> scope) {
        if (scope == null || scope.isEmpty()) {
            return List.of();
        }
        return data.stream().filter(item -> contains(scope, extractor.apply(item))).toList();
    }
}
