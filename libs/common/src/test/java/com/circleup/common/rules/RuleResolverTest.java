package com.circleup.common.rules;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

class RuleResolverTest {

    @Test
    void resolveFallsBackToInMemoryDefaultsWhenSourceHasNoRules() {
        RuleResolver resolver = new RuleResolver((scope, id) -> Optional.empty());

        RuleSet resolved = resolver.resolve(RuleContext.of("org-missing", "US"));

        assertThat(resolved).isEqualTo(RuleSet.DEFAULT);
    }

    @Test
    void resolveUsesGlobalRulesWhenNoRegionOrOrgOverridesExist() {
        InMemoryRuleSource source = new InMemoryRuleSource(
                new RuleSet(3, 40, 14, 100, 15, 6)
        );
        RuleResolver resolver = new RuleResolver(source);

        RuleSet globalOnly = resolver.resolve(RuleContext.global());
        RuleSet unknownScopes = resolver.resolve("org-123", "APAC");

        assertThat(globalOnly).isEqualTo(new RuleSet(3, 40, 14, 100, 15, 6));
        assertThat(unknownScopes).isEqualTo(globalOnly);
    }

    @Test
    void resolveAppliesRegionOverridesOverGlobal() {
        InMemoryRuleSource source = new InMemoryRuleSource(
                new RuleSet(2, 50, 13, 120, 10, 8)
        );
        source.setRegion("EU", RuleSet.builder()
                .minAge(16)
                .maxImageMb(5)
                .build());

        RuleResolver resolver = new RuleResolver(source);

        RuleSet resolved = resolver.resolve(RuleContext.forRegion("EU"));

        assertThat(resolved).isEqualTo(new RuleSet(2, 50, 16, 120, 5, 8));
    }

    @Test
    void resolveAppliesOrgOverridesOverBothRegionAndGlobal() {
        InMemoryRuleSource source = new InMemoryRuleSource(
                new RuleSet(2, 50, 13, 120, 10, 8)
        );
        source.setRegion("EU", RuleSet.builder()
                .minAge(16)
                .maxGroupSize(100)
                .maxImageMb(5)
                .build());
        source.setOrg("org-acme", RuleSet.builder()
                .minAge(18)
                .maxGroupSize(25)
                .maxCallUsers(12)
                .build());

        RuleResolver resolver = new RuleResolver(source);

        RuleSet resolved = resolver.resolve("org-acme", "EU");

        // org overrides minAge (18), maxGroupSize (25), maxCallUsers (12);
        // region overrides maxImageMb (5);
        // global provides minGroupSize (2) and maxAge (120).
        assertThat(resolved).isEqualTo(new RuleSet(2, 25, 18, 120, 5, 12));
    }

    @Test
    void resolveCachesOnMissAndServesSubsequentReadsFromCacheUntilInvalidated() {
        InMemoryRuleSource backingSource = new InMemoryRuleSource(
                new RuleSet(2, 50, 13, 120, 10, 8)
        );
        backingSource.setRegion("IN", RuleSet.builder().maxImageMb(12).build());
        backingSource.setOrg("org-1", RuleSet.builder().maxCallUsers(16).build());

        AtomicInteger sourceLookups = new AtomicInteger();
        RuleSource countingSource = (scope, id) -> {
            sourceLookups.incrementAndGet();
            return backingSource.findByScope(scope, id);
        };

        RedisRulesCache cache = createInMemoryRedisCache(Duration.ofMinutes(10));
        RuleResolver resolver = new RuleResolver(countingSource, cache);
        RuleContext context = RuleContext.of("org-1", "IN");

        // First call: cache miss -> queries source (3 scope lookups: GLOBAL, REGION, ORG)
        RuleSet first = resolver.resolve(context);
        assertThat(first.maxCallUsers()).isEqualTo(16);
        assertThat(first.maxImageMb()).isEqualTo(12);
        assertThat(sourceLookups.get()).isEqualTo(3);

        // Mutate underlying source while cache is still warm
        backingSource.setOrg("org-1", RuleSet.builder().maxCallUsers(32).build());

        // Second call: cache hit -> returns cached value without touching RuleSource
        RuleSet cached = resolver.resolve(context);
        assertThat(cached).isEqualTo(first);
        assertThat(sourceLookups.get()).isEqualTo(3);

        // Invalidate cache -> third call misses cache, reads updated rules from RuleSource
        resolver.invalidate(context);
        RuleSet afterInvalidation = resolver.resolve(context);
        assertThat(afterInvalidation.maxCallUsers()).isEqualTo(32);
        assertThat(sourceLookups.get()).isEqualTo(6);
    }

    @Test
    void resolveSkipsRuleSourceCompletelyOnMockCacheHit() {
        RuleSource ruleSource = mock(RuleSource.class);
        RulesCache cache = mock(RulesCache.class);
        RuleContext context = RuleContext.of("org-cached", "US");
        RuleSet expected = new RuleSet(4, 30, 18, 99, 20, 10);

        when(cache.get(context)).thenReturn(Optional.of(expected));

        RuleResolver resolver = new RuleResolver(ruleSource, cache);
        RuleSet actual = resolver.resolve(context);

        assertThat(actual).isEqualTo(expected);
        verify(cache, times(1)).get(context);
        verify(cache, never()).put(context, expected);
        verify(ruleSource, never()).findByScope(RuleScope.GLOBAL, null);
        verify(ruleSource, never()).findByScope(RuleScope.REGION, "US");
        verify(ruleSource, never()).findByScope(RuleScope.ORG, "org-cached");
    }

    @SuppressWarnings("unchecked")
    private static RedisRulesCache createInMemoryRedisCache(Duration ttl) {
        Map<String, String> store = new HashMap<>();
        StringRedisTemplate template = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);

        when(template.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(org.mockito.ArgumentMatchers.anyString()))
                .thenAnswer(inv -> store.get(inv.getArgument(0, String.class)));
        org.mockito.Mockito.doAnswer(inv -> {
            store.put(inv.getArgument(0, String.class), inv.getArgument(1, String.class));
            return null;
        }).when(valueOps).set(
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.any(Duration.class)
        );
        when(template.delete(org.mockito.ArgumentMatchers.anyString()))
                .thenAnswer(inv -> store.remove(inv.getArgument(0, String.class)) != null);

        return new RedisRulesCache(template, ttl);
    }
}
