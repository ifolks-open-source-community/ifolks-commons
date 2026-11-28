package org.ifolks.commons.rest.security;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.ifolks.commons.log.logger.AccessLogger;
import org.ifolks.commons.log.logger.ErrorLogger;
import org.ifolks.commons.rest.exception.RestExceptionHandler;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.mvc.method.annotation.ExceptionHandlerExceptionResolver;

import tools.jackson.databind.json.JsonMapper;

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

	@Test
	public void testEndToEndBridgeWithRestExceptionHandlerWritesProblemDetail() throws Exception {
		RestExceptionHandler advice = new RestExceptionHandler(new AccessLogger(), new ErrorLogger());

		ExceptionHandlerExceptionResolver configuredResolver = new ExceptionHandlerExceptionResolver();
		configuredResolver.setMessageConverters(List.of(new JacksonJsonHttpMessageConverter()));
		org.springframework.context.support.StaticApplicationContext ctx = new org.springframework.context.support.StaticApplicationContext();
		ctx.getBeanFactory().registerSingleton("restExceptionHandler", advice);
		ctx.refresh();
		configuredResolver.setApplicationContext(ctx);
		configuredResolver.afterPropertiesSet();

		RestSecurityExceptionHandler securityBridge = new RestSecurityExceptionHandler(configuredResolver);

		MockHttpServletRequest req401 = new MockHttpServletRequest("GET", "/api/secure");
		MockHttpServletResponse res401 = new MockHttpServletResponse();
		securityBridge.commence(req401, res401, new BadCredentialsException("Missing JWT"));
		Assertions.assertEquals(401, res401.getStatus());
		Assertions.assertTrue(res401.getContentAsString().contains("\"detail\":\"unauthorized\""));

		MockHttpServletRequest req403 = new MockHttpServletRequest("DELETE", "/api/admin");
		MockHttpServletResponse res403 = new MockHttpServletResponse();
		securityBridge.handle(req403, res403, new AuthorizationDeniedException("Admin required"));
		Assertions.assertEquals(403, res403.getStatus());
		Assertions.assertTrue(res403.getContentAsString().contains("\"detail\":\"access.denied\""));
	}
}
