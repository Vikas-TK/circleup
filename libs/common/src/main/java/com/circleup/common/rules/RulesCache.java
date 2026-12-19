package com.circleup.common.rules;

import java.time.Duration;
import java.util.Optional;

/**
 * Cache abstraction for resolved {@link RuleSet} entries keyed by {@link RuleContext}.
 */
public interface RulesCache {

    /**
     * Retrieves cached rules for the given context.
     *
     * @param context resolution context
     * @return cached {@link RuleSet}, or {@link Optional#empty()} on cache miss
     */
    Optional<RuleSet> get(RuleContext context);

    /**
     * Stores resolved rules for the given context using the cache's default TTL.
     *
     * @param context resolution context
     * @param rules   resolved rules to cache
     */
    void put(RuleContext context, RuleSet rules);

    /**
     * Stores resolved rules for the given context using an explicit TTL.
     *
     * @param context resolution context
     * @param rules   resolved rules to cache
     * @param ttl     time-to-live duration (must be positive)
     */
    void put(RuleContext context, RuleSet rules, Duration ttl);

    /**
     * Evicts any cached rules entry for the given context.
     *
     * @param context resolution context
     */
    void invalidate(RuleContext context);
}
