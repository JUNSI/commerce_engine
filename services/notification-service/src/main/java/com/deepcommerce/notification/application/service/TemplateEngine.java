package com.deepcommerce.notification.application.service;

import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public class TemplateEngine {

    private static final Pattern VARIABLE_PATTERN = Pattern.compile("\\$\\{([^}]+)\\}");

    public String render(String template, Map<String, Object> context) {
        if (template == null || context == null) {
            return template;
        }
        Matcher matcher = VARIABLE_PATTERN.matcher(template);
        StringBuffer result = new StringBuffer();
        while (matcher.find()) {
            String key = matcher.group(1);
            Object value = context.get(key);
            matcher.appendReplacement(result, value != null ? Matcher.quoteReplacement(value.toString()) : "");
        }
        matcher.appendTail(result);
        return result.toString();
    }
}
