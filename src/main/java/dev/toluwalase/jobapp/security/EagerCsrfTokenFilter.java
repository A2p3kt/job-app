package dev.toluwalase.jobapp.security;

import java.io.IOException;

import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Resolves the deferred CSRF token before the view renders.
 * <p>
 * Spring Security creates the token lazily, the first time a template asks for it.
 * On a large page Thymeleaf may already have flushed (committed) part of the response
 * by then, and the session that stores the token can no longer be created — which with
 * Spring Session fails the request outright. Touching the token up front avoids that.
 * Skipped for JSON API and actuator requests, which never render forms.
 */
class EagerCsrfTokenFilter extends OncePerRequestFilter {

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return path.startsWith("/api/") || path.startsWith("/actuator/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        CsrfToken token = (CsrfToken) request.getAttribute(CsrfToken.class.getName());
        if (token != null) {
            token.getToken();
        }
        chain.doFilter(request, response);
    }
}
