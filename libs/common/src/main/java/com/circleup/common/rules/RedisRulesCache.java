package com.circleup.common.rules;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Redis-backed {@link RulesCache} using Spring Data Redis {@link StringRedisTemplate} and JSON
 * serialization with a configurable TTL.
 */
public class RedisRulesCache implements RulesCache {

    /** Default cache TTL when none is explicitly configured. */
    public static final Duration DEFAULT_TTL = Duration.ofMinutes(15);

    /** Default Redis key prefix. */
    public static final String DEFAULT_KEY_PREFIX = "circleup:rules";

    private static final Logger log = LoggerFactory.getLogger(RedisRulesCache.class);
    private static final String ABSENT_SEGMENT = "_";

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final Duration defaultTtl;
    private final String keyPrefix;

    /**
     * Creates a {@link RedisRulesCache} with {@link #DEFAULT_TTL} and {@link #DEFAULT_KEY_PREFIX}.
     *
     * @param redisTemplate Spring Data Redis string template
     */
    public RedisRulesCache(StringRedisTemplate redisTemplate) {
        this(redisTemplate, JsonMapper.builder().build(), DEFAULT_TTL, DEFAULT_KEY_PREFIX);
    }

    /**
     * Creates a {@link RedisRulesCache} with a custom default TTL and {@link #DEFAULT_KEY_PREFIX}.
     *
     * @param redisTemplate Spring Data Redis string template
     * @param defaultTtl    default entry expiration duration (must be positive)
     */
    public RedisRulesCache(StringRedisTemplate redisTemplate, Duration defaultTtl) {
        this(redisTemplate, JsonMapper.builder().build(), defaultTtl, DEFAULT_KEY_PREFIX);
    }

    /**
     * Creates a fully customized {@link RedisRulesCache}.
     *
     * @param redisTemplate Spring Data Redis string template
     * @param objectMapper  Jackson {@link ObjectMapper} for JSON serialization
     * @param defaultTtl    default entry expiration duration (must be positive)
     * @param keyPrefix     Redis key prefix (must not be blank)
     */
    public RedisRulesCache(
            StringRedisTemplate redisTemplate,
            ObjectMapper objectMapper,
            Duration defaultTtl,
            String keyPrefix
    ) {
        this.redisTemplate = Objects.requireNonNull(redisTemplate, "redisTemplate must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
        this.defaultTtl = requirePositiveTtl(defaultTtl);
        if (keyPrefix == null || keyPrefix.isBlank()) {
            throw new IllegalArgumentException("keyPrefix must not be blank");
        }
        this.keyPrefix = keyPrefix.trim();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<RuleSet> get(RuleContext context) {
        Objects.requireNonNull(context, "context must not be null");
        return get(buildKey(context));
    }

    /**
     * Retrieves cached rules using a raw Redis key.
     *
     * @param key Redis key (must not be blank)
     * @return cached {@link RuleSet}, or {@link Optional#empty()} on cache miss or unreadable payload
     */
    public Optional<RuleSet> get(String key) {
        String validKey = requireNonBlankKey(key);
        String payload = redisTemplate.opsForValue().get(validKey);
        if (payload == null || payload.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(objectMapper.readValue(payload, RuleSet.class));
        } catch (JacksonException ex) {
            log.warn("Failed to deserialize cached rules for key '{}', treating as cache miss", validKey, ex);
            return Optional.empty();
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void put(RuleContext context, RuleSet rules) {
        put(context, rules, defaultTtl);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void put(RuleContext context, RuleSet rules, Duration ttl) {
        Objects.requireNonNull(context, "context must not be null");
        put(buildKey(context), rules, ttl);
    }

    /**
     * Stores rules under a raw Redis key with the given TTL.
     *
     * @param key   Redis key (must not be blank)
     * @param rules rules to serialize and store (must not be {@code null})
     * @param ttl   time-to-live duration (must be positive)
     */
    public void put(String key, RuleSet rules, Duration ttl) {
        String validKey = requireNonBlankKey(key);
        Objects.requireNonNull(rules, "rules must not be null");
        Duration validTtl = requirePositiveTtl(ttl);
        try {
            String json = objectMapper.writeValueAsString(rules);
            redisTemplate.opsForValue().set(validKey, json, validTtl);
        } catch (JacksonException ex) {
            throw new IllegalStateException("Failed to serialize rules for key '" + validKey + "'", ex);
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void invalidate(RuleContext context) {
        Objects.requireNonNull(context, "context must not be null");
        invalidate(buildKey(context));
    }

    /**
     * Evicts a cached entry by raw Redis key.
     *
     * @param key Redis key (must not be blank)
     */
    public void invalidate(String key) {
        redisTemplate.delete(requireNonBlankKey(key));
    }

    /**
     * Returns the configured default TTL for cached entries.
     *
     * @return default TTL
     */
    public Duration getDefaultTtl() {
        return defaultTtl;
    }

    /**
     * Returns the configured Redis key prefix.
     *
     * @return key prefix
     */
    public String getKeyPrefix() {
        return keyPrefix;
    }

    /**
     * Builds the deterministic Redis cache key for a {@link RuleContext}.
     *
     * @param context resolution context
     * @return Redis key
     */
    public String buildKey(RuleContext context) {
        Objects.requireNonNull(context, "context must not be null");
        String orgSegment = encodeSegment(context.orgId());
        String regionSegment = encodeSegment(context.regionCode());
        return keyPrefix + ":org:" + orgSegment + ":region:" + regionSegment;
    }

    private static String encodeSegment(String value) {
        if (value == null) {
            return ABSENT_SEGMENT;
        }
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static Duration requirePositiveTtl(Duration ttl) {
        Objects.requireNonNull(ttl, "ttl must not be null");
        if (ttl.isZero() || ttl.isNegative()) {
            throw new IllegalArgumentException("ttl must be positive, got: " + ttl);
        }
        return ttl;
    }

    private static String requireNonBlankKey(String key) {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("key must not be blank");
        }
        return key;
    }
}
