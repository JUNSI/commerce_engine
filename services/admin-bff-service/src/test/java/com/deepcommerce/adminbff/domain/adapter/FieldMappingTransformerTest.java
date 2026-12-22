package com.deepcommerce.adminbff.domain.adapter;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class FieldMappingTransformerTest {
    private final FieldMappingTransformer transformer = new FieldMappingTransformer();

    private FieldMapping field(String source, String target, String rule) {
        var mapping = new FieldMapping();
        mapping.setSourceField(source);
        mapping.setTargetField(target);
        mapping.setTransformRule(rule);
        mapping.setActive(true);
        return mapping;
    }

    private Object transform(String value, String rule) {
        return transformer.transform(Map.of("input", value), List.of(field("input", "output", rule))).get("output");
    }

    @ParameterizedTest
    @CsvSource({"TRIM,' x ',x", "LOWER,SKU,sku", "UPPERCASE,sku,SKU", "PREFIX:CE-,42,CE-42",
            "SUFFIX:-crm,42,42-crm", "'MAP:{A:accepted,B:blocked}',B,blocked", "'MAP:{A:accepted}',Z,Z",
            "DATE_FORMAT,21/12/2026,2026-12-21", "DATE_FORMAT,2026/12/21 11:22:33,2026-12-21T11:22:33",
            "DATE_FORMAT,2026-12-21T11:22:33,2026-12-21T11:22:33", "'MASK:2,4',abcd,ab**",
            "'MASK:1,2147483647',abcd,a***", "NONE,001,001"})
    void supportedRulesPreserveExpectedRepresentation(String rule, String value, String expected) {
        assertThat(transform(value, rule)).isEqualTo(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"MASK", "MASK:", "MASK:x,3", "MASK:2,0", "MASK:-1,3", "MASK:1,-2",
            "MASK:1,3,", "MASK:1,3,4", "MASK:5,2", "MASK:2147483648,1"})
    void invalidMaskNeverDisclosesSource(String rule) {
        assertThat(transform("abcd", rule)).isEqualTo("***");
    }

    @Test
    void convertsStructuredJsonAndQuantity() {
        assertThat(transform("{\"qty\":3}", "JSON_PARSE")).isEqualTo(Map.of("qty", 3));
        assertThat(transform("[1,2]", "JSON_PARSE")).isEqualTo(List.of(1, 2));
        assertThat(transform(" ", "JSON_PARSE")).isNull();
        assertThat(transform("3", "MULTIPLY:10")).isEqualTo(30.0);
        assertThat(transform("30", "DIVIDE:10")).isEqualTo(3.0);
    }

    @Test
    void nestedOverridesMustNotMutateOriginalMapsInEitherDirection() {
        var customer = new LinkedHashMap<String, Object>(Map.of("name", "Alice"));
        Map<String, Object> source = Map.of("customer", customer, "newName", "Bob");
        var rules = List.of(field("customer", "contact", null), field("newName", "contact.name", null));
        var result = transformer.transform(source, rules);
        assertThat(result).isEqualTo(Map.of("contact", Map.of("name", "Bob")));
        assertThat(customer).containsEntry("name", "Alice");
        var reverse = transformer.reverseTransform(source,
                List.of(field("contact", "customer", null), field("contact.name", "newName", null)));
        assertThat(reverse).isEqualTo(result);
        assertThat(customer).containsEntry("name", "Alice");
    }

    @Test
    void skipInactiveAndEmptyPathsAndRespectMappingOrder() {
        var inactive = field("id", "ignored", "NONE");
        inactive.setActive(false);
        var rules = List.of(inactive, field(" ", "ignored", "NONE"), field("id", " ", null),
                field("id", "external.id", null), field("id", "external.id", "PREFIX:OMS-"),
                field("id.missing", "missing", null));
        var target = transformer.transform(Map.of("id", "42"), rules);
        assertThat(target).containsOnlyKeys("external", "missing").containsEntry("missing", null);
        assertThat(target.get("external")).isEqualTo(Map.of("id", "OMS-42"));
        assertThat(transformer.reverseTransform(target, rules.subList(0, 5))).containsOnlyKeys("id");
    }

    @Test
    void noConfigurationPreservesFields() {
        Map<String, Object> source = Map.of("id", "001");
        assertThat(transformer.transform(source, List.of())).isEqualTo(source).isNotSameAs(source);
        assertThat(transformer.reverseTransform(source, null)).isEqualTo(source).isNotSameAs(source);
    }
}
