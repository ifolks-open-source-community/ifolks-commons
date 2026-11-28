package org.ifolks.commons.rest.security;

import java.io.IOException;
import java.util.Objects;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.web.servlet.HandlerExceptionResolver;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Lightweight Spring Security bridge delegating filter-chain {@link AuthenticationException} (401)
 * and {@link AccessDeniedException} (403) failures to Spring MVC's {@link HandlerExceptionResolver}.
 * <p>
 * Wiring this bean into a {@code SecurityFilterChain} ensures that security rejections flow through
 * {@link org.ifolks.commons.rest.exception.RestExceptionHandler}, producing standardized RFC 7807
 * {@code ProblemDetail} responses and consistent {@code ACCESS_LOG} / {@code ERROR_LOG} traces.
 */
public class RestSecurityExceptionHandler implements AuthenticationEntryPoint, AccessDeniedHandler {

	private final HandlerExceptionResolver handlerExceptionResolver;

	public RestSecurityExceptionHandler(HandlerExceptionResolver handlerExceptionResolver) {
		this.handlerExceptionResolver = Objects.requireNonNull(handlerExceptionResolver, "handlerExceptionResolver must not be null");
	}

	@Override
	public void commence(HttpServletRequest request, HttpServletResponse response,
			AuthenticationException authException) throws IOException, ServletException {
		handlerExceptionResolver.resolveException(request, response, null, authException);
	}

	@Override
	public void handle(HttpServletRequest request, HttpServletResponse response,
			AccessDeniedException accessDeniedException) throws IOException, ServletException {
		handlerExceptionResolver.resolveException(request, response, null, accessDeniedException);
	}
}
