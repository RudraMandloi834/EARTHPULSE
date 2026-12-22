package com.earthpulse.api.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;

/**
 * Servlet filter that enforces bearer-token authentication on mutation endpoints.
 * <p>
 * Requests matching the protected path/method patterns must supply a valid
 * {@code Authorization: Bearer <EARTHPULSE_ADMIN_API_KEY>} header. All other
 * requests (including GET read-only endpoints, health checks, and actuator probes)
 * pass through untouched.
 * <p>
 * A blank key only passes through in development when
 * {@link AdminAuthProperties#isAllowUnauthenticatedDev()} is enabled. The
 * {@link AdminAuthConfigurationGuard} additionally prevents the application from starting with a
 * blank key under the {@code prod} profile; this filter rejects such requests as a second line of
 * defence.
 * <p>
 * Uses {@link MessageDigest#isEqual(byte[], byte[])} for constant-time comparison and
 * never logs the configured key or the supplied token value.
 */
@Component
@Order(1)
public class AdminAuthFilter extends OncePerRequestFilter {

    private static final String AUTH_HEADER = "Authorization";
    private static final String BEARER_PREFIX = "Bearer ";

    /**
     * API path prefixes that contain administrative mutation endpoints.
     * Only non-safe HTTP methods (POST/PUT/PATCH/DELETE) on these prefixes are protected.
     * Read-only GET endpoints under the same prefixes remain public.
     */
    private static final List<String> PROTECTED_PREFIXES = List.of(
            "/api/v1/collection",
            "/api/v1/processing",
            "/api/v1/ingestion",
            "/api/v1/publishers"
    );

    private static final List<String> PROTECTED_READ_PATHS = List.of(
            "/api/v1/cricket/diagnostics"
    );

    private final AdminAuthProperties adminAuthProperties;
    private final Environment environment;

    public AdminAuthFilter(AdminAuthProperties adminAuthProperties, Environment environment) {
        this.adminAuthProperties = adminAuthProperties;
        this.environment = environment;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = resolvePath(request);
        String method = request.getMethod();

        boolean isMutation = !"GET".equalsIgnoreCase(method)
                && !"HEAD".equalsIgnoreCase(method)
                && !"OPTIONS".equalsIgnoreCase(method);

        // Health checks and actuator probes must always remain public.
        boolean isHealthOrActuator = path.startsWith("/api/v1/health")
                || path.startsWith("/actuator");

        boolean isProtectedPath = PROTECTED_PREFIXES.stream().anyMatch(path::startsWith);
        boolean isProtectedRead = PROTECTED_READ_PATHS.stream().anyMatch(path::startsWith);

        return !((isMutation && isProtectedPath) || isProtectedRead) || isHealthOrActuator;
    }

    /**
     * Resolve the request path independent of servlet-container behaviour. {@code getServletPath()}
     * is empty in MockMvc and in some container configurations, so prefer the request URI and strip
     * any configured context path.
     */
    private static String resolvePath(HttpServletRequest request) {
        String path = request.getRequestURI();
        String contextPath = request.getContextPath();
        if (path == null) {
            path = request.getServletPath();
        }
        if (path == null) {
            return "";
        }
        if (contextPath != null && !contextPath.isEmpty() && path.startsWith(contextPath)) {
            path = path.substring(contextPath.length());
        }
        return path;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {

        String configuredKey = adminAuthProperties.getApiKey();

        // No key: only reachable in development with the explicit opt-in, because the
        // startup guard rejects a blank key in production. Never pass through in prod.
        if (configuredKey == null || configuredKey.isBlank()) {
            if (environment.acceptsProfiles(Profiles.of(AdminAuthConfigurationGuard.PRODUCTION_PROFILE))) {
                reject(response, "Admin authentication is not configured");
                return;
            }
            filterChain.doFilter(request, response);
            return;
        }

        String authHeader = request.getHeader(AUTH_HEADER);
        if (authHeader == null || !authHeader.startsWith(BEARER_PREFIX)) {
            reject(response, "Missing or invalid Authorization header");
            return;
        }

        String token = authHeader.substring(BEARER_PREFIX.length()).trim();

        // Constant-time comparison to avoid leaking timing information about the key.
        boolean valid = MessageDigest.isEqual(
                token.getBytes(StandardCharsets.UTF_8),
                configuredKey.getBytes(StandardCharsets.UTF_8)
        );

        if (!valid) {
            reject(response, "Invalid admin API key");
            return;
        }

        filterChain.doFilter(request, response);
    }

    private void reject(HttpServletResponse response, String message) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType("application/json");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write("{\"error\":\"UNAUTHORIZED\",\"message\":\"" + message + "\"}");
    }
}
