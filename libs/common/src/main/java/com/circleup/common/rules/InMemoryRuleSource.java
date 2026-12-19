package com.circleup.common.rules;

import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Thread-safe in-memory {@link RuleSource} suitable for local configuration defaults and unit tests.
 */
public class InMemoryRuleSource implements RuleSource {

    private static final String GLOBAL_KEY = "__GLOBAL__";

    private final ConcurrentMap<ScopeKey, RuleSet> store = new ConcurrentHashMap<>();

    /**
     * Creates an {@link InMemoryRuleSource} pre-populated with {@link RuleSet#DEFAULT} at
     * {@link RuleScope#GLOBAL}.
     */
    public InMemoryRuleSource() {
        store.put(new ScopeKey(RuleScope.GLOBAL, GLOBAL_KEY), RuleSet.DEFAULT);
    }

    /**
     * Creates an {@link InMemoryRuleSource} with a custom initial global rule set.
     *
     * @param globalDefaults initial global rules (must not be {@code null})
     */
    public InMemoryRuleSource(RuleSet globalDefaults) {
        Objects.requireNonNull(globalDefaults, "globalDefaults must not be null");
        store.put(new ScopeKey(RuleScope.GLOBAL, GLOBAL_KEY), globalDefaults);
    }

    @Override
    public Optional<RuleSet> findByScope(RuleScope scope, String scopeId) {
        Objects.requireNonNull(scope, "scope must not be null");
        return Optional.ofNullable(store.get(toKey(scope, scopeId)));
    }

    /**
     * Sets or replaces the global rules.
     *
     * @param rules global rule set
     */
    public void setGlobal(RuleSet rules) {
        Objects.requireNonNull(rules, "rules must not be null");
        store.put(new ScopeKey(RuleScope.GLOBAL, GLOBAL_KEY), rules);
    }

    /**
     * Sets or replaces rule overrides for a region.
     *
     * @param regionCode region code (must not be blank)
     * @param rules      region rule overrides
     */
    public void setRegion(String regionCode, RuleSet rules) {
        Objects.requireNonNull(rules, "rules must not be null");
        store.put(toKey(RuleScope.REGION, requireNonBlank("regionCode", regionCode)), rules);
    }

    /**
     * Sets or replaces rule overrides for an organization.
     *
     * @param orgId organization identifier (must not be blank)
     * @param rules organization rule overrides
     */
    public void setOrg(String orgId, RuleSet rules) {
        Objects.requireNonNull(rules, "rules must not be null");
        store.put(toKey(RuleScope.ORG, requireNonBlank("orgId", orgId)), rules);
    }

    /**
     * Removes any configured rules for the given scope and identifier.
     *
     * @param scope   rule scope
     * @param scopeId scope identifier (ignored for {@link RuleScope#GLOBAL})
     */
    public void remove(RuleScope scope, String scopeId) {
        Objects.requireNonNull(scope, "scope must not be null");
        store.remove(toKey(scope, scopeId));
    }

    private static ScopeKey toKey(RuleScope scope, String scopeId) {
        if (scope == RuleScope.GLOBAL) {
            return new ScopeKey(RuleScope.GLOBAL, GLOBAL_KEY);
        }
        return new ScopeKey(scope, requireNonBlank("scopeId", scopeId));
    }

    private static String requireNonBlank(String field, String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return value.trim();
    }

    private record ScopeKey(RuleScope scope, String id) {
    }
}
