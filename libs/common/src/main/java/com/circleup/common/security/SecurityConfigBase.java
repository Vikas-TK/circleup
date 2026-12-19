package com.circleup.common.security;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

import java.util.Arrays;
import java.util.Objects;

/**
 * Reusable stateless Spring Security configuration base for CircleUp microservices.
 *
 * <p>Enforces stateless session management, {@code ADMIN} role protection on {@code /admin/**}
 * and {@code /api/v1/admin/**}, authenticated access by default, and decoupled error handling via
 * standard Spring Security {@link AuthenticationEntryPoint} and {@link AccessDeniedHandler}
 * interfaces so Person A's {@code A-05} error handlers can be plugged in directly.
 */
public abstract class SecurityConfigBase {

    private static final String[] ADMIN_PATTERNS = {"/api/v1/admin/**", "/admin/**"};
    private static final String[] DEFAULT_PUBLIC_PATTERNS = {"/actuator/health"};

    /**
     * Service-specific public endpoints (for example {@code /api/v1/auth/login}).
     * Wildcard catch-alls such as {@code /**} are rejected to prevent global auth bypasses.
     */
    protected String[] publicEndpoints() {
        return new String[0];
    }

    /**
     * Hook for service-specific authorization rules before {@code anyRequest().authenticated()}.
     */
    protected void customizeAuthorization(
            AuthorizeHttpRequestsConfigurer<HttpSecurity>.AuthorizationManagerRequestMatcherRegistry auth
    ) {
        // Default: no additional rules beyond public endpoints, admin routes, and authenticated fallback.
    }

    /**
     * Builds the stateless {@link SecurityFilterChain} using default HTTP status error handlers
     * when {@code A-05} custom handlers are not yet supplied.
     */
    protected SecurityFilterChain buildSecurityFilterChain(
            HttpSecurity http,
            GatewayHeaderFilter gatewayHeaderFilter
    ) throws Exception {
        return buildSecurityFilterChain(
                http,
                gatewayHeaderFilter,
                defaultAuthenticationEntryPoint(),
                defaultAccessDeniedHandler()
        );
    }

    /**
     * Builds the stateless {@link SecurityFilterChain} integrating external
     * {@link AuthenticationEntryPoint} and {@link AccessDeniedHandler} implementations (e.g. {@code A-05}).
     */
    protected SecurityFilterChain buildSecurityFilterChain(
            HttpSecurity http,
            GatewayHeaderFilter gatewayHeaderFilter,
            AuthenticationEntryPoint authenticationEntryPoint,
            AccessDeniedHandler accessDeniedHandler
    ) throws Exception {
        Objects.requireNonNull(http, "http must not be null");
        Objects.requireNonNull(gatewayHeaderFilter, "gatewayHeaderFilter must not be null");
        Objects.requireNonNull(authenticationEntryPoint, "authenticationEntryPoint must not be null");
        Objects.requireNonNull(accessDeniedHandler, "accessDeniedHandler must not be null");

        String[] servicePublicEndpoints = sanitizePublicEndpoints(publicEndpoints());

        http
                .csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(authenticationEntryPoint)
                        .accessDeniedHandler(accessDeniedHandler)
                )
                .authorizeHttpRequests(auth -> {
                    auth.requestMatchers(ADMIN_PATTERNS).hasRole("ADMIN");
                    auth.requestMatchers(DEFAULT_PUBLIC_PATTERNS).permitAll();
                    if (servicePublicEndpoints.length > 0) {
                        auth.requestMatchers(servicePublicEndpoints).permitAll();
                    }
                    customizeAuthorization(auth);
                    auth.anyRequest().authenticated();
                })
                .addFilterBefore(gatewayHeaderFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    protected static AuthenticationEntryPoint defaultAuthenticationEntryPoint() {
        return (request, response, authException) ->
                response.sendError(HttpServletResponse.SC_UNAUTHORIZED, "Unauthorized");
    }

    protected static AccessDeniedHandler defaultAccessDeniedHandler() {
        return (request, response, accessDeniedException) ->
                response.sendError(HttpServletResponse.SC_FORBIDDEN, "Forbidden");
    }

    private static String[] sanitizePublicEndpoints(String[] endpoints) {
        if (endpoints == null || endpoints.length == 0) {
            return new String[0];
        }
        return Arrays.stream(endpoints)
                .filter(Objects::nonNull)
                .map(String::trim)
                .peek(pattern -> {
                    if (pattern.isEmpty()
                            || "/**".equals(pattern)
                            || "/*".equals(pattern)
                            || "*".equals(pattern)
                            || "/api/**".equals(pattern)
                            || "/api/v1/**".equals(pattern)) {
                        throw new IllegalArgumentException(
                                "Disallowed overly broad public endpoint pattern: '" + pattern + "'"
                        );
                    }
                })
                .toArray(String[]::new);
    }
}

