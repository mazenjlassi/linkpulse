package com.linkpulse.auth;

import com.linkpulse.common.exception.InvalidTokenException;
import com.linkpulse.user.User;
import com.linkpulse.user.UserPrincipal;
import com.linkpulse.user.UserRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Stateless bearer-token authentication.
 * <p>
 * The JWT proves who the caller is; the user row is then loaded from PostgreSQL so that a disabled account
 * or a role change takes effect immediately rather than when the access token expires.
 * Not a {@code @Component} on purpose: it is instantiated by {@code SecurityConfig} so Spring Boot does not
 * auto-register it a second time outside the security filter chain.
 */
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    public static final String AUTH_ERROR_ATTRIBUTE = "linkpulse.authError";
    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtService jwtService;
    private final UserRepository userRepository;

    public JwtAuthenticationFilter(JwtService jwtService, UserRepository userRepository) {
        this.jwtService = jwtService;
        this.userRepository = userRepository;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header != null && header.startsWith(BEARER_PREFIX)
                && SecurityContextHolder.getContext().getAuthentication() == null) {
            String token = header.substring(BEARER_PREFIX.length()).trim();
            try {
                JwtService.AccessTokenClaims claims = jwtService.parseAccessToken(token);
                User user = userRepository.findById(claims.userId()).orElse(null);
                if (user != null && user.isEnabled()) {
                    UserPrincipal principal = UserPrincipal.from(user);
                    UsernamePasswordAuthenticationToken authentication =
                            new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities());
                    authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                    SecurityContextHolder.getContext().setAuthentication(authentication);
                } else if (user != null) {
                    request.setAttribute(AUTH_ERROR_ATTRIBUTE, "Account is disabled");
                }
            } catch (InvalidTokenException ex) {
                SecurityContextHolder.clearContext();
                request.setAttribute(AUTH_ERROR_ATTRIBUTE, ex.getMessage());
            }
        }
        filterChain.doFilter(request, response);
    }
}
