package com.circleup.common.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/**
 * Servlet filter that converts verified APISIX gateway identity headers
 * ({@code X-User-Id}, {@code X-User-Role}, {@code X-User-Region}, optional {@code X-User-Org})
 * into a Spring Security {@link CurrentUser} authentication principal.
 *
 * <p>Fail-closed by default: until a confirmed gateway-to-service trust verifier is plugged in,
 * {@link GatewayTrustVerifier#FAIL_CLOSED} rejects any request carrying identity headers rather
 * than trusting unverified client-supplied headers.
 */
public class GatewayHeaderFilter extends OncePerRequestFilter {

    public static final String HEADER_USER_ID = "X-User-Id";
    public static final String HEADER_USER_ROLE = "X-User-Role";
    public static final String HEADER_USER_REGION = "X-User-Region";
    public static final String HEADER_USER_ORG = "X-User-Org";

    /**
     * Strategy for verifying that incoming identity headers originated from the trusted APISIX gateway
     * (e.g. via explicit APISIX certificate identity verification when approved by the team).
     */
    @FunctionalInterface
    public interface GatewayTrustVerifier {
        /**
         * Fail-closed verifier rejecting all gateway identity headers until gateway trust is configured.
         */
        GatewayTrustVerifier FAIL_CLOSED = request -> false;

        boolean isTrusted(HttpServletRequest request);
    }

    private final GatewayTrustVerifier trustVerifier;
    private final AuthenticationEntryPoint authenticationEntryPoint;

    /**
     * Creates a fail-closed filter that rejects any request carrying {@code X-User-*} headers.
     */
    public GatewayHeaderFilter(AuthenticationEntryPoint authenticationEntryPoint) {
        this(GatewayTrustVerifier.FAIL_CLOSED, authenticationEntryPoint);
    }

    public GatewayHeaderFilter(
            GatewayTrustVerifier trustVerifier,
            AuthenticationEntryPoint authenticationEntryPoint
    ) {
        this.trustVerifier = Objects.requireNonNull(trustVerifier, "trustVerifier must not be null");
        this.authenticationEntryPoint = Objects.requireNonNull(
                authenticationEntryPoint,
                "authenticationEntryPoint must not be null"
        );
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        if (!hasAnyIdentityHeader(request)) {
            filterChain.doFilter(request, response);
            return;
        }

        if (!trustVerifier.isTrusted(request)) {
            reject(request, response, new InsufficientAuthenticationException(
                    "Untrusted request carrying gateway identity headers"
            ));
            return;
        }

        final CurrentUser currentUser;
        try {
            currentUser = parseCurrentUser(request);
        } catch (IllegalArgumentException ex) {
            reject(request, response, new BadCredentialsException(
                    "Malformed gateway identity headers: " + ex.getMessage(), ex
            ));
            return;
        }

        SimpleGrantedAuthority authority = new SimpleGrantedAuthority(
                "ROLE_" + currentUser.role().toUpperCase(Locale.ROOT)
        );
        UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
                currentUser,
                null,
                List.of(authority)
        );
        authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));

        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);

        try {
            filterChain.doFilter(request, response);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private static boolean hasAnyIdentityHeader(HttpServletRequest request) {
        return request.getHeader(HEADER_USER_ID) != null
                || request.getHeader(HEADER_USER_ROLE) != null
                || request.getHeader(HEADER_USER_REGION) != null
                || request.getHeader(HEADER_USER_ORG) != null;
    }

    private static CurrentUser parseCurrentUser(HttpServletRequest request) {
        String rawUserId = singleHeader(request, HEADER_USER_ID);
        if (rawUserId == null || rawUserId.isBlank()) {
            throw new IllegalArgumentException("Missing required header " + HEADER_USER_ID);
        }
        UUID userId = UUID.fromString(rawUserId.trim());

        String role = singleHeader(request, HEADER_USER_ROLE);
        if (role == null || role.isBlank()) {
            throw new IllegalArgumentException("Missing required header " + HEADER_USER_ROLE);
        }

        String region = singleHeader(request, HEADER_USER_REGION);
        if (region == null || region.isBlank()) {
            throw new IllegalArgumentException("Missing required header " + HEADER_USER_REGION);
        }

        String orgId = singleHeader(request, HEADER_USER_ORG);
        return new CurrentUser(userId, role, region, orgId);
    }

    private static String singleHeader(HttpServletRequest request, String name) {
        List<String> values = Collections.list(request.getHeaders(name));
        if (values.isEmpty()) {
            return null;
        }
        if (values.size() > 1) {
            throw new IllegalArgumentException("Duplicate header " + name);
        }
        return values.get(0);
    }

    private void reject(
            HttpServletRequest request,
            HttpServletResponse response,
            AuthenticationException exception
    ) throws IOException, ServletException {
        SecurityContextHolder.clearContext();
        authenticationEntryPoint.commence(request, response, exception);
    }
}

