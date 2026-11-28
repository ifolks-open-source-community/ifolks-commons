package org.ifolks.commons.rest.aspect.logging;

import java.util.Collections;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.http.MockHttpInputMessage;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import jakarta.validation.ConstraintViolationException;

public class RestLoggingAspectTest {

	@AfterEach
	public void tearDown() {
		RequestContextHolder.resetRequestAttributes();
	}

	@Test
	public void testExceptionStatusAndLabelResolution() {
		RestLoggingAspect aspect = new RestLoggingAspect();

		Exception unreadable = new HttpMessageNotReadableException("bad json", new MockHttpInputMessage(new byte[0]));
		Assertions.assertEquals("400", aspect.resolveExceptionHttpStatus(unreadable));
		Assertions.assertEquals("invalid.payload", aspect.resolveExceptionLabel(unreadable, "400"));

		Exception constraint = new ConstraintViolationException("invalid", Collections.emptySet());
		Assertions.assertEquals("400", aspect.resolveExceptionHttpStatus(constraint));
		Assertions.assertEquals("invalid.arguments", aspect.resolveExceptionLabel(constraint, "400"));

		Exception missingParam = new MissingServletRequestParameterException("id", "Long");
		Assertions.assertEquals("400", aspect.resolveExceptionHttpStatus(missingParam));
		Assertions.assertEquals("missing.parameter", aspect.resolveExceptionLabel(missingParam, "400"));

		Exception auth = new BadCredentialsException("expired");
		Assertions.assertEquals("401", aspect.resolveExceptionHttpStatus(auth));
		Assertions.assertEquals("unauthorized", aspect.resolveExceptionLabel(auth, "401"));

		Exception denied = new AccessDeniedException("denied");
		Assertions.assertEquals("403", aspect.resolveExceptionHttpStatus(denied));
		Assertions.assertEquals("access.denied", aspect.resolveExceptionLabel(denied, "403"));

		Exception authDenied = new AuthorizationDeniedException("denied");
		Assertions.assertEquals("403", aspect.resolveExceptionHttpStatus(authDenied));
		Assertions.assertEquals("access.denied", aspect.resolveExceptionLabel(authDenied, "403"));

		Exception boom = new RuntimeException("boom");
		Assertions.assertEquals("500", aspect.resolveExceptionHttpStatus(boom));
		Assertions.assertEquals("boom", aspect.resolveExceptionLabel(boom, "500"));
	}

	@Test
	public void testOnExceptionLoggedMarksCurrentServletRequest() {
		MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/items");
		RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

		RestLoggingAspect aspect = new RestLoggingAspect();
		aspect.onExceptionLogged(new RuntimeException("boom"));

		Assertions.assertEquals(Boolean.TRUE, request.getAttribute(RestLoggingAspect.EXCEPTION_LOGGED_ATTRIBUTE));
	}
}
