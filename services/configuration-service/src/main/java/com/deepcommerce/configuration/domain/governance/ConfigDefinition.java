package com.deepcommerce.configuration.domain.governance;

import java.util.Objects;
import java.util.Set;

/** Trusted catalog metadata. Business values originate at the Maison, never at Group. */
public record ConfigDefinition(String key, Owner owner, Type type, Risk risk,
                               Set<ConfigScope.Level> overrides, Set<String> allowedValues,
                               String groupDefault, boolean locked) {
    public enum Owner { GROUP_TECHNICAL, MAISON_BUSINESS, EXTERNAL }
    public enum Type { BOOLEAN, CHOICE }
    public enum Risk { STANDARD, HIGH }

    public ConfigDefinition {
        ConfigScope.exact(key);
        Objects.requireNonNull(owner);
        Objects.requireNonNull(type);
        Objects.requireNonNull(risk);
        overrides = Set.copyOf(overrides);
        allowedValues = Set.copyOf(allowedValues);
        if (allowedValues.isEmpty()) throw new IllegalArgumentException("Missing value domain");
        allowedValues.forEach(ConfigScope::exact);
        if (type == Type.BOOLEAN && !Set.of("true", "false").containsAll(allowedValues)) {
            throw new IllegalArgumentException("Invalid boolean domain");
        }
        if (groupDefault != null && (owner != Owner.GROUP_TECHNICAL || !allowedValues.contains(groupDefault))) {
            throw new IllegalArgumentException("Only a technical default in the allowed domain can be inherited");
        }
        if ((locked && (groupDefault == null || !overrides.isEmpty()))
                || (owner == Owner.EXTERNAL && !overrides.isEmpty())) {
            throw new IllegalArgumentException("Read-only definitions cannot grant changes");
        }
    }
}
