package org.ifolks.commons.rest.security;

import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.web.servlet.HandlerExceptionResolver;

public class RestSecurityExceptionHandlerTest {

	@Test
	public void testCommenceDelegatesAuthenticationExceptionToResolver() throws Exception {
		AtomicReference<Exception> captured = new AtomicReference<>();
		HandlerExceptionResolver resolver = (req, res, handler, ex) -> {
			captured.set(ex);
			return null;
		};

		RestSecurityExceptionHandler handler = new RestSecurityExceptionHandler(resolver);
		BadCredentialsException ex = new BadCredentialsException("Invalid JWT");

		handler.commence(new MockHttpServletRequest(), new MockHttpServletResponse(), ex);

		Assertions.assertSame(ex, captured.get());
	}

	@Test
	public void testHandleDelegatesAccessDeniedAndAuthorizationDeniedToResolver() throws Exception {
		AtomicReference<Exception> captured = new AtomicReference<>();
		HandlerExceptionResolver resolver = (req, res, handler, ex) -> {
			captured.set(ex);
			return null;
		};

		RestSecurityExceptionHandler handler = new RestSecurityExceptionHandler(resolver);

		AccessDeniedException denied = new AccessDeniedException("Forbidden");
		handler.handle(new MockHttpServletRequest(), new MockHttpServletResponse(), denied);
		Assertions.assertSame(denied, captured.get());

		AuthorizationDeniedException authDenied = new AuthorizationDeniedException("Authorization denied");
		handler.handle(new MockHttpServletRequest(), new MockHttpServletResponse(), authDenied);
		Assertions.assertSame(authDenied, captured.get());
	}
}
