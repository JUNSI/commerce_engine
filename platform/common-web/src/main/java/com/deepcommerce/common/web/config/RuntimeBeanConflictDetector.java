package com.deepcommerce.common.web.config;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationContext;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.stereotype.Component;
import org.springframework.util.ClassUtils;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Fails fast when aggregated Runtime classpath modules expose duplicate HTTP mappings.
 * Bean-definition overriding is not relied upon; Spring's default fail-fast behavior
 * handles duplicate bean names and this guard covers conflicting controller routes.
 */
@Slf4j
@Component
public class RuntimeBeanConflictDetector {
    private final ApplicationContext context;

    public RuntimeBeanConflictDetector(ApplicationContext context) {
        this.context = context;
    }

    @PostConstruct
    public void detectConflicts() {
        Map<String, String> routes = new LinkedHashMap<>();
        for (String beanName : context.getBeanDefinitionNames()) {
            Class<?> type = context.getType(beanName);
            if (type == null) {
                continue;
            }
            Class<?> userType = ClassUtils.getUserClass(type);
            if (!AnnotatedElementUtils.hasAnnotation(userType, RestController.class)) {
                continue;
            }
            RequestMapping typeMapping = AnnotatedElementUtils.findMergedAnnotation(userType, RequestMapping.class);
            String[] prefixes = typeMapping != null && typeMapping.path().length > 0
                ? typeMapping.path() : new String[]{""};
            for (Method method : userType.getDeclaredMethods()) {
                MappingSpec spec = mappingSpec(method);
                if (spec == null) {
                    continue;
                }
                for (String prefix : prefixes) {
                    for (String path : spec.paths()) {
                        String route = normalize(prefix, path);
                        for (String httpMethod : spec.methods()) {
                            String key = httpMethod + " " + route;
                            String owner = userType.getName() + "#" + method.getName();
                            String existing = routes.putIfAbsent(key, owner);
                            if (existing != null && !existing.equals(owner)) {
                                throw new IllegalStateException(
                                    "Duplicate HTTP mapping " + key + " declared by " + existing + " and " + owner);
                            }
                        }
                    }
                }
            }
        }
        log.info("Runtime controller mapping check passed. Routes checked: {}", routes.size());
    }

    private MappingSpec mappingSpec(Method method) {
        RequestMapping mapping = AnnotatedElementUtils.findMergedAnnotation(method, RequestMapping.class);
        if (mapping == null) {
            return null;
        }
        String[] paths = mapping.path().length > 0 ? mapping.path() : mapping.value();
        if (paths.length == 0) {
            paths = new String[]{""};
        }
        String[] methods;
        if (mapping.method().length > 0) {
            methods = Arrays.stream(mapping.method()).map(RequestMethod::name).toArray(String[]::new);
        } else if (AnnotatedElementUtils.hasAnnotation(method, GetMapping.class)) {
            methods = new String[]{"GET"};
        } else if (AnnotatedElementUtils.hasAnnotation(method, PostMapping.class)) {
            methods = new String[]{"POST"};
        } else if (AnnotatedElementUtils.hasAnnotation(method, PutMapping.class)) {
            methods = new String[]{"PUT"};
        } else if (AnnotatedElementUtils.hasAnnotation(method, DeleteMapping.class)) {
            methods = new String[]{"DELETE"};
        } else if (AnnotatedElementUtils.hasAnnotation(method, PatchMapping.class)) {
            methods = new String[]{"PATCH"};
        } else {
            methods = new String[]{"GET", "POST", "PUT", "DELETE", "PATCH"};
        }
        return new MappingSpec(paths, methods);
    }

    private static String normalize(String prefix, String path) {
        String left = prefix == null ? "" : prefix.trim();
        String right = path == null ? "" : path.trim();
        String combined = ("/" + left + "/" + right).replaceAll("/+", "/");
        if (combined.length() > 1 && combined.endsWith("/")) {
            combined = combined.substring(0, combined.length() - 1);
        }
        return combined;
    }

    private record MappingSpec(String[] paths, String[] methods) {
    }
}
