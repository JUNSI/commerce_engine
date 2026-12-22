package com.deepcommerce.adminbff.domain.adapter;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.*;

/**
 * P0: 字段映射执行引擎 — 将 Commerce Engine 内部字段转换为 OMS 目标字段。
 *
 * <p>支持规则：
 * <ul>
 *   <li>NONE    — 透传</li>
 *   <li>UPPER   — 转大写</li>
 *   <li>LOWER   — 转小写</li>
 *   <li>TRIM    — 去首尾空格</li>
 *   <li>JSON_PARSE — 将 JSON 字符串解析为 Map/List</li>
 *   <li>DATE_FORMAT — 统一格式化为 ISO-8601（自动识别常见输入格式）</li>
 * </ul>
 *
 * <p>字段路径支持点号嵌套，例如 {@code order.customer.name}。
 */
@Slf4j
@Component
public class FieldMappingTransformer {

    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * 对输入数据执行字段映射转换。
     *
     * @param source   源数据（CE 内部格式）
     * @param mappings 已排序的字段映射列表（按 sortOrder 升序）
     * @return 转换后的目标数据（OMS 格式）
     */
    public Map<String, Object> transform(Map<String, Object> source, List<FieldMapping> mappings) {
        Map<String, Object> target = new LinkedHashMap<>();

        if (mappings == null || mappings.isEmpty()) {
            // 无映射时直接透传原数据
            return new LinkedHashMap<>(source);
        }

        for (FieldMapping fm : mappings) {
            if (!Boolean.TRUE.equals(fm.getActive())) {
                continue;
            }
            String srcPath = fm.getSourceField();
            String tgtPath = fm.getTargetField();
            String rule = fm.getTransformRule();
            if (srcPath == null || srcPath.isBlank() || tgtPath == null || tgtPath.isBlank()) {
                continue;
            }

            Object rawValue = resolvePath(source, srcPath);
            Object transformed = applyRule(rawValue, rule);
            setPath(target, tgtPath, transformed);
        }

        return target;
    }

    /**
     * 反向映射：将 OMS 响应字段映射回 CE 内部字段。
     * 复用同一套 mappings，只是交换 source/target 方向。
     */
    public Map<String, Object> reverseTransform(Map<String, Object> omsResponse, List<FieldMapping> mappings) {
        Map<String, Object> ce = new LinkedHashMap<>();
        if (mappings == null || mappings.isEmpty()) {
            return new LinkedHashMap<>(omsResponse);
        }
        for (FieldMapping fm : mappings) {
            if (!Boolean.TRUE.equals(fm.getActive())) continue;
            String srcPath = fm.getTargetField();   // OMS 字段
            String tgtPath = fm.getSourceField();   // CE 字段
            if (srcPath == null || srcPath.isBlank() || tgtPath == null || tgtPath.isBlank()) continue;
            Object raw = resolvePath(omsResponse, srcPath);
            setPath(ce, tgtPath, raw);
        }
        return ce;
    }

    /* ---------- internal helpers ---------- */

    @SuppressWarnings("unchecked")
    private Object resolvePath(Map<String, Object> root, String path) {
        String[] segments = path.split("\\.");
        Object current = root;
        for (String seg : segments) {
            if (current instanceof Map<?, ?> m) {
                current = m.get(seg);
            } else {
                return null;
            }
        }
        return current;
    }

    @SuppressWarnings("unchecked")
    private void setPath(Map<String, Object> root, String path, Object value) {
        String[] segments = path.split("\\.");
        Map<String, Object> current = root;
        for (int i = 0; i < segments.length - 1; i++) {
            String seg = segments[i];
            Object next = current.get(seg);
            // A parent mapping can point directly into the source. Copy before overriding a child.
            Map<String, Object> child = next instanceof Map<?, ?>
                    ? new LinkedHashMap<>((Map<String, Object>) next) : new LinkedHashMap<>();
            current.put(seg, child);
            current = child;
        }
        current.put(segments[segments.length - 1], value);
    }

    private Object applyRule(Object value, String rule) {
        if (value == null) return null;
        String r = rule == null ? "NONE" : rule.trim();
        String rUpper = r.toUpperCase(Locale.ROOT);
        // Simple rules
        return switch (rUpper) {
            case "UPPER", "UPPERCASE" -> value.toString().toUpperCase(Locale.ROOT);
            case "LOWER", "LOWERCASE" -> value.toString().toLowerCase(Locale.ROOT);
            case "TRIM" -> value.toString().trim();
            case "JSON_PARSE" -> parseJson(value.toString());
            case "DATE_FORMAT" -> formatDate(value.toString());
            default -> {
                // Parameterized rules: PREFIX:xxx, SUFFIX:xxx, MULTIPLY:n, DIVIDE:n, MAP:{...}
                if (rUpper.startsWith("PREFIX:")) {
                    String prefix = r.substring(7);
                    yield prefix + value;
                }
                if (rUpper.startsWith("SUFFIX:")) {
                    String suffix = r.substring(7);
                    yield value + suffix;
                }
                if (rUpper.startsWith("MULTIPLY:")) {
                    String param = r.substring(9);
                    try {
                        double factor = Double.parseDouble(param);
                        double num = Double.parseDouble(value.toString());
                        yield num * factor;
                    } catch (NumberFormatException e) {
                        yield value;
                    }
                }
                if (rUpper.startsWith("DIVIDE:")) {
                    String param = r.substring(7);
                    try {
                        double divisor = Double.parseDouble(param);
                        double num = Double.parseDouble(value.toString());
                        yield num / divisor;
                    } catch (NumberFormatException e) {
                        yield value;
                    }
                }
                if (rUpper.startsWith("MAP:")) {
                    String param = r.substring(4);
                    yield applyMap(value.toString(), param);
                }
                if (rUpper.equals("MASK")) {
                    yield REDACTED;
                }
                if (rUpper.startsWith("MASK:")) {
                    String param = r.substring(5);
                    yield applyMask(value.toString(), param);
                }
                yield value; // NONE or unknown
            }
        };
    }

    private String applyMap(String value, String param) {
        // param format: {key1:val1,key2:val2}
        String inner = param.trim();
        if (inner.startsWith("{")) inner = inner.substring(1);
        if (inner.endsWith("}")) inner = inner.substring(0, inner.length() - 1);
        Map<String, String> map = new HashMap<>();
        for (String pair : inner.split(",")) {
            String[] kv = pair.split(":", 2);
            if (kv.length == 2) {
                map.put(kv[0].trim(), kv[1].trim());
            }
        }
        return map.getOrDefault(value.trim(), value);
    }

    // Some legacy callers fall back to the original payload on a mapping exception.
    // Never let an invalid mask disclose the input or trigger that fallback.
    private static final String REDACTED = "***";

    private String applyMask(String value, String param) {
        // param format: start,length  e.g. "3,4" -> keep first 3, mask 4 chars, keep rest
        String[] parts = param.split(",", -1);
        if (parts.length != 2) return REDACTED;
        int start;
        int length;
        try {
            start = Integer.parseInt(parts[0].trim());
            length = Integer.parseInt(parts[1].trim());
        } catch (NumberFormatException e) {
            return REDACTED;
        }
        if (start < 0 || length <= 0 || start >= value.length()) {
            return REDACTED;
        }
        int count = Math.min(length, value.length() - start);
        return value.substring(0, start) + "*".repeat(count) + value.substring(start + count);
    }

    private Object parseJson(String json) {
        if (json == null || json.isBlank()) return null;
        json = json.trim();
        try {
            if (json.startsWith("[")) {
                return objectMapper.readValue(json, List.class);
            }
            return objectMapper.readValue(json, Map.class);
        } catch (Exception e) {
            log.warn("Invalid JSON in mapped field");
            return json;
        }
    }

    private String formatDate(String raw) {
        if (raw == null || raw.isBlank()) return null;
        raw = raw.trim();
        // 自动尝试常见格式
        List<DateTimeFormatter> formatters = List.of(
                DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
                DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm:ss"),
                DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss"),
                DateTimeFormatter.ofPattern("yyyy-MM-dd"),
                DateTimeFormatter.ofPattern("yyyy/MM/dd"),
                DateTimeFormatter.ofPattern("dd/MM/yyyy"),
                DateTimeFormatter.ISO_LOCAL_DATE_TIME,
                DateTimeFormatter.ISO_LOCAL_DATE
        );
        for (DateTimeFormatter fmt : formatters) {
            try {
                if (raw.contains("T")) {
                    return LocalDateTime.parse(raw, DateTimeFormatter.ISO_LOCAL_DATE_TIME).toString();
                }
                if (raw.contains(":")) {
                    return LocalDateTime.parse(raw, fmt).toString();
                }
                return LocalDate.parse(raw, fmt).toString();
            } catch (DateTimeParseException ignored) {
                // try next
            }
        }
        log.warn("Invalid date in mapped field");
        return raw;
    }
}
