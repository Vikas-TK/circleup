package com.circleup.common.rules;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

class RedisRulesCacheTest {

    private Map<String, String> backingStore;
    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> valueOps;
    private RedisRulesCache cache;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        backingStore = new HashMap<>();
        redisTemplate = mock(StringRedisTemplate.class);
        valueOps = mock(ValueOperations.class);

        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(anyString())).thenAnswer(inv -> backingStore.get(inv.getArgument(0, String.class)));
        doAnswer(inv -> {
            backingStore.put(inv.getArgument(0, String.class), inv.getArgument(1, String.class));
            return null;
        }).when(valueOps).set(anyString(), anyString(), any(Duration.class));
        when(redisTemplate.delete(anyString()))
                .thenAnswer(inv -> backingStore.remove(inv.getArgument(0, String.class)) != null);

        cache = new RedisRulesCache(redisTemplate, Duration.ofMinutes(20));
    }

    @Test
    void getReturnsEmptyOnCacheMiss() {
        Optional<RuleSet> result = cache.get(RuleContext.of("org-1", "EU"));

        assertThat(result).isEmpty();
    }

    @Test
    void putAndGetRoundTripsRulesWithConfiguredDefaultTtl() {
        RuleContext context = RuleContext.of("org-1", "EU");
        RuleSet rules = new RuleSet(2, 40, 16, 110, 8, 10);
        String expectedKey = cache.buildKey(context);

        cache.put(context, rules);
        Optional<RuleSet> hit = cache.get(context);

        assertThat(hit).contains(rules);
        verify(valueOps).set(eq(expectedKey), anyString(), eq(Duration.ofMinutes(20)));
    }

    @Test
    void putWithExplicitTtlUsesProvidedDuration() {
        RuleContext context = RuleContext.forRegion("US");
        RuleSet rules = RuleSet.DEFAULT;
        Duration customTtl = Duration.ofSeconds(45);

        cache.put(context, rules, customTtl);

        verify(valueOps).set(eq(cache.buildKey(context)), anyString(), eq(customTtl));
    }

    @Test
    void invalidateEvictsCachedEntry() {
        RuleContext context = RuleContext.forOrg("org-99");
        cache.put(context, RuleSet.DEFAULT);
        assertThat(cache.get(context)).contains(RuleSet.DEFAULT);

        cache.invalidate(context);

        assertThat(cache.get(context)).isEmpty();
        verify(redisTemplate).delete(cache.buildKey(context));
    }

    @Test
    void getReturnsEmptyWhenCachedJsonIsMalformed() {
        RuleContext context = RuleContext.global();
        backingStore.put(cache.buildKey(context), "{not-valid-json");

        assertThat(cache.get(context)).isEmpty();
    }

    @Test
    void buildKeySafelyEncodesDelimiters() {
        String keyA = cache.buildKey(RuleContext.of("org:a", "EU"));
        String keyB = cache.buildKey(RuleContext.of("org", "a:EU"));

        assertThat(keyA).isNotEqualTo(keyB);
    }

    @Test
    void rejectsNonPositiveTtl() {
        assertThatThrownBy(() -> new RedisRulesCache(redisTemplate, Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> cache.put(RuleContext.global(), RuleSet.DEFAULT, Duration.ofSeconds(-5)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
