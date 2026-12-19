package com.circleup.common.rules;

import java.util.Objects;
import java.util.Optional;

/**
 * Resolves effective CircleUp {@link RuleSet} values following strict {@code org > region > global}
 * precedence.
 *
 * <p>Resolution merges non-null overrides in order from lowest to highest precedence:
 * <ol>
 *   <li>In-memory fallback defaults (defaults to {@link RuleSet#DEFAULT})</li>
 *   <li>{@link RuleScope#GLOBAL} rules from {@link RuleSource}</li>
 *   <li>{@link RuleScope#REGION} rules from {@link RuleSource} (if {@code regionCode} is present)</li>
 *   <li>{@link RuleScope#ORG} rules from {@link RuleSource} (if {@code orgId} is present)</li>
 * </ol>
 *
 * <p>When a {@link RulesCache} is configured, {@link #resolve(RuleContext)} performs cache-aside
 * lookup and population, and {@link #invalidate(RuleContext)} evicts the cached entry.
 */
public class RuleResolver {

    private final RuleSource ruleSource;
    private final RulesCache rulesCache;
    private final RuleSet fallbackDefaults;

    /**
     * Creates a {@link RuleResolver} without caching using {@link RuleSet#DEFAULT} as fallback.
     *
     * @param ruleSource source for scope-level rules
     */
    public RuleResolver(RuleSource ruleSource) {
        this(ruleSource, null, RuleSet.DEFAULT);
    }

    /**
     * Creates a cache-aside {@link RuleResolver} using {@link RuleSet#DEFAULT} as fallback.
     *
     * @param ruleSource source for scope-level rules
     * @param rulesCache optional rules cache (may be {@code null} to disable caching)
     */
    public RuleResolver(RuleSource ruleSource, RulesCache rulesCache) {
        this(ruleSource, rulesCache, RuleSet.DEFAULT);
    }

    /**
     * Creates a {@link RuleResolver} with explicit cache and fallback defaults.
     *
     * @param ruleSource       source for scope-level rules (must not be {@code null})
     * @param rulesCache       optional rules cache (may be {@code null} to disable caching)
     * @param fallbackDefaults in-memory base defaults (must not be {@code null})
     */
    public RuleResolver(RuleSource ruleSource, RulesCache rulesCache, RuleSet fallbackDefaults) {
        this.ruleSource = Objects.requireNonNull(ruleSource, "ruleSource must not be null");
        this.rulesCache = rulesCache;
        this.fallbackDefaults = Objects.requireNonNull(fallbackDefaults, "fallbackDefaults must not be null");
    }

    /**
     * Resolves the effective {@link RuleSet} for the specified organization and region using
     * {@code org > region > global} precedence.
     *
     * @param orgId      optional organization identifier
     * @param regionCode optional region code
     * @return resolved {@link RuleSet}
     */
    public RuleSet resolve(String orgId, String regionCode) {
        return resolve(RuleContext.of(orgId, regionCode));
    }

    /**
     * Resolves the effective {@link RuleSet} for the given {@link RuleContext} using
     * {@code org > region > global} precedence.
     *
     * @param context resolution context (must not be {@code null})
     * @return resolved {@link RuleSet}
     */
    public RuleSet resolve(RuleContext context) {
        Objects.requireNonNull(context, "context must not be null");
        if (rulesCache != null) {
            Optional<RuleSet> cached = rulesCache.get(context);
            if (cached.isPresent()) {
                return cached.get();
            }
        }

        RuleSet globalRules = ruleSource.findByScope(RuleScope.GLOBAL, null).orElse(null);
        RuleSet regionRules = context.hasRegion()
                ? ruleSource.findByScope(RuleScope.REGION, context.regionCode()).orElse(null)
                : null;
        RuleSet orgRules = context.hasOrg()
                ? ruleSource.findByScope(RuleScope.ORG, context.orgId()).orElse(null)
                : null;

        RuleSet resolved = merge(orgRules, regionRules, globalRules, fallbackDefaults);
        if (rulesCache != null) {
            rulesCache.put(context, resolved);
        }
        return resolved;
    }

    /**
     * Invalidates any cached rules entry for the specified organization and region.
     *
     * @param orgId      optional organization identifier
     * @param regionCode optional region code
     */
    public void invalidate(String orgId, String regionCode) {
        invalidate(RuleContext.of(orgId, regionCode));
    }

    /**
     * Invalidates any cached rules entry for the given {@link RuleContext}.
     * No-op if no cache is configured.
     *
     * @param context resolution context (must not be {@code null})
     */
    public void invalidate(RuleContext context) {
        Objects.requireNonNull(context, "context must not be null");
        if (rulesCache != null) {
            rulesCache.invalidate(context);
        }
    }

    /**
     * Merges explicit {@code org}, {@code region}, and {@code global} rules over
     * {@link RuleSet#DEFAULT} using {@code org > region > global} precedence.
     *
     * @param orgRules    optional organization overrides
     * @param regionRules optional region overrides
     * @param globalRules optional global rules
     * @return merged {@link RuleSet}
     */
    public static RuleSet merge(RuleSet orgRules, RuleSet regionRules, RuleSet globalRules) {
        return merge(orgRules, regionRules, globalRules, RuleSet.DEFAULT);
    }

    /**
     * Merges explicit {@code org}, {@code region}, and {@code global} rules over custom base
     * defaults using {@code org > region > global} precedence.
     *
     * @param orgRules     optional organization overrides
     * @param regionRules  optional region overrides
     * @param globalRules  optional global rules
     * @param baseDefaults base fallback rules (must not be {@code null})
     * @return merged {@link RuleSet}
     */
    public static RuleSet merge(
            RuleSet orgRules,
            RuleSet regionRules,
            RuleSet globalRules,
            RuleSet baseDefaults
    ) {
        RuleSet effective = Objects.requireNonNull(baseDefaults, "baseDefaults must not be null");
        if (globalRules != null) {
            effective = globalRules.mergeWithFallback(effective);
        }
        if (regionRules != null) {
            effective = regionRules.mergeWithFallback(effective);
        }
        if (orgRules != null) {
            effective = orgRules.mergeWithFallback(effective);
        }
        return effective;
    }
}
