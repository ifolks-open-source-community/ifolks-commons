package org.ifolks.commons.rest.exception;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.ifolks.commons.api.exception.ApplicationException;
import org.ifolks.commons.api.exception.TechnicalError;
import org.ifolks.commons.api.exception.repository.ObjectNotFoundException;
import org.ifolks.commons.api.exception.repository.ResourceNotFoundException;
import org.ifolks.commons.api.exception.state.InvalidStateException;
import org.ifolks.commons.log.context.RequestContextHolder;
import org.ifolks.commons.log.logger.AccessLogger;
import org.ifolks.commons.log.logger.ErrorLogger;
import org.ifolks.commons.rest.aspect.logging.RestLoggingAspect;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.http.MockHttpInputMessage;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import jakarta.validation.ConstraintViolationException;

public class RestExceptionHandlerTest {

	private RestExceptionHandler restExceptionHandler;
	private RecordingAccessLogger recordingAccessLogger;
	private RecordingErrorLogger recordingErrorLogger;

	static class RecordingAccessLogger extends AccessLogger {
		final List<String> requests = new ArrayList<>();
		final List<String> responses = new ArrayList<>();
		final List<String> correlationIds = new ArrayList<>();

		@Override
		public void logRequest(String transactionType, Object requestBody) {
			requests.add(transactionType);
			correlationIds.add(MDC.get("correlationId"));
		}

		@Override
		public void logResponse(String transactionType, Object responseBody, Long responseTimeMillis,
				String responseStatus, String responseLabel) {
			responses.add(transactionType + "|" + responseStatus + "|" + responseLabel);
		}
	}

	static class RecordingErrorLogger extends ErrorLogger {
		final List<String> errors = new ArrayList<>();

		RecordingErrorLogger() {
			setPrintErrorStackInRootLogger(false);
		}

		@Override
		public void logApplicationException(ApplicationException e) {
			errors.add("APP|" + e.getHttpErrorCode() + "|" + e.getMessage());
		}

		@Override
		public void logException(Exception e, String status, String label) {
			errors.add("EX|" + status + "|" + label);
		}
	}

	@SuppressWarnings("unused")
	private void sampleMethod(String param) {
	}

	private MethodParameter sampleMethodParameter() throws NoSuchMethodException {
		Method method = RestExceptionHandlerTest.class.getDeclaredMethod("sampleMethod", String.class);
		return new MethodParameter(method, 0);
	}

	@BeforeEach
	public void setUp() {
		restExceptionHandler = new RestExceptionHandler();
		restExceptionHandler.setPrintErrorStackInRootLogger(false);
		recordingAccessLogger = new RecordingAccessLogger();
		recordingErrorLogger = new RecordingErrorLogger();
	}

	@AfterEach
	public void tearDown() {
		org.springframework.web.context.request.RequestContextHolder.resetRequestAttributes();
		RequestContextHolder.unbind();
	}

	@Test
	public void testApplicationExceptionNoDetails() {
		String message = "test";
		ApplicationException e = new TestException(message);

		ProblemDetail problemDetail = restExceptionHandler.handleApplicationException(e);

		Assertions.assertEquals(HttpStatus.INTERNAL_SERVER_ERROR.value(), problemDetail.getStatus());
		Assertions.assertEquals(message, problemDetail.getDetail());
		Assertions.assertEquals(TestException.class.getName(), problemDetail.getProperties().get("exception"));
	}

	@Test
	public void testObjectNotFoundException() {
		String message = "object not found";
		ObjectNotFoundException e = new ObjectNotFoundException(message);

		ProblemDetail problemDetail = restExceptionHandler.handleApplicationException(e);

		Assertions.assertEquals(HttpStatus.BAD_REQUEST.value(), problemDetail.getStatus());
		Assertions.assertEquals(message, problemDetail.getDetail());
		Assertions.assertEquals("400", e.getHttpErrorCode());
	}

	@Test
	public void testResourceNotFoundException() {
		String message = "resource not found";
		ResourceNotFoundException e = new ResourceNotFoundException(message);

		ProblemDetail problemDetail = restExceptionHandler.handleApplicationException(e);

		Assertions.assertEquals(HttpStatus.NOT_FOUND.value(), problemDetail.getStatus());
		Assertions.assertEquals(message, problemDetail.getDetail());
		Assertions.assertEquals("404", e.getHttpErrorCode());
	}

	@Test
	public void testInvalidStateException() {
		String message = "invalid state";
		InvalidStateException e = new InvalidStateException(message);

		ProblemDetail problemDetail = restExceptionHandler.handleApplicationException(e);

		Assertions.assertEquals(HttpStatus.CONFLICT.value(), problemDetail.getStatus());
		Assertions.assertEquals(message, problemDetail.getDetail());
		Assertions.assertEquals("409", e.getHttpErrorCode());
	}

	@Test
	public void testAccessDeniedAndAuthorizationDeniedExceptions() {
		ProblemDetail denied = restExceptionHandler.handleApplicationException(new AccessDeniedException("Access is denied"));
		Assertions.assertEquals(HttpStatus.FORBIDDEN.value(), denied.getStatus());
		Assertions.assertEquals("access.denied", denied.getDetail());
		Assertions.assertEquals("AccessDeniedException", denied.getProperties().get("exception"));

		ProblemDetail authDenied = restExceptionHandler.handleApplicationException(new AuthorizationDeniedException("Not allowed"));
		Assertions.assertEquals(HttpStatus.FORBIDDEN.value(), authDenied.getStatus());
		Assertions.assertEquals("access.denied", authDenied.getDetail());
		Assertions.assertEquals("AccessDeniedException", authDenied.getProperties().get("exception"));
	}

	@Test
	public void testAuthenticationExceptionMappedTo401() {
		ProblemDetail detail = restExceptionHandler.handleAuthenticationException(new BadCredentialsException("Bad token"));
		Assertions.assertEquals(HttpStatus.UNAUTHORIZED.value(), detail.getStatus());
		Assertions.assertEquals("unauthorized", detail.getDetail());
		Assertions.assertEquals("AuthenticationException", detail.getProperties().get("exception"));
	}

	@Test
	public void testBadRequestMappings() throws Exception {
		HttpMessageNotReadableException unreadable = new HttpMessageNotReadableException(
				"Malformed JSON", new MockHttpInputMessage(new byte[0]));
		ProblemDetail pUnreadable = restExceptionHandler.handleException(unreadable);
		Assertions.assertEquals(HttpStatus.BAD_REQUEST.value(), pUnreadable.getStatus());
		Assertions.assertEquals("invalid.payload", pUnreadable.getDetail());
		Assertions.assertEquals("HttpMessageNotReadableException", pUnreadable.getProperties().get("exception"));

		MethodParameter mp = sampleMethodParameter();
		MethodArgumentNotValidException notValid = new MethodArgumentNotValidException(
				mp, new BeanPropertyBindingResult("target", "target"));
		ProblemDetail pNotValid = restExceptionHandler.handleException(notValid);
		Assertions.assertEquals(HttpStatus.BAD_REQUEST.value(), pNotValid.getStatus());
		Assertions.assertEquals("invalid.arguments", pNotValid.getDetail());
		Assertions.assertEquals("InvalidArgumentException", pNotValid.getProperties().get("exception"));

		ConstraintViolationException constraintEx = new ConstraintViolationException("invalid", Collections.emptySet());
		ProblemDetail pConstraint = restExceptionHandler.handleException(constraintEx);
		Assertions.assertEquals(HttpStatus.BAD_REQUEST.value(), pConstraint.getStatus());
		Assertions.assertEquals("invalid.arguments", pConstraint.getDetail());
		Assertions.assertEquals("InvalidArgumentException", pConstraint.getProperties().get("exception"));

		MethodArgumentTypeMismatchException mismatch = new MethodArgumentTypeMismatchException(
				"abc", Long.class, "id", mp, new NumberFormatException());
		ProblemDetail pMismatch = restExceptionHandler.handleException(mismatch);
		Assertions.assertEquals(HttpStatus.BAD_REQUEST.value(), pMismatch.getStatus());
		Assertions.assertEquals("invalid.arguments", pMismatch.getDetail());
		Assertions.assertEquals("InvalidArgumentException", pMismatch.getProperties().get("exception"));

		MissingServletRequestParameterException missingParam = new MissingServletRequestParameterException("page", "int");
		ProblemDetail pMissingParam = restExceptionHandler.handleException(missingParam);
		Assertions.assertEquals(HttpStatus.BAD_REQUEST.value(), pMissingParam.getStatus());
		Assertions.assertEquals("missing.parameter", pMissingParam.getDetail());
		Assertions.assertEquals("MissingServletRequestParameterException", pMissingParam.getProperties().get("exception"));

		MissingRequestHeaderException missingHeader = new MissingRequestHeaderException("X-Tenant", mp);
		ProblemDetail pMissingHeader = restExceptionHandler.handleException(missingHeader);
		Assertions.assertEquals(HttpStatus.BAD_REQUEST.value(), pMissingHeader.getStatus());
		Assertions.assertEquals("missing.parameter", pMissingHeader.getDetail());
		Assertions.assertEquals("MissingRequestHeaderException", pMissingHeader.getProperties().get("exception"));
	}

	@Test
	public void testUnexpectedExceptionMappedTo500TechnicalError() {
		ProblemDetail detail = restExceptionHandler.handleException(new RuntimeException("boom"));
		Assertions.assertEquals(HttpStatus.INTERNAL_SERVER_ERROR.value(), detail.getStatus());
		Assertions.assertEquals(TechnicalError.ERROR_UNKNOWN, detail.getDetail());
		Assertions.assertEquals(TechnicalError.class.getName(), detail.getProperties().get("exception"));
	}

	@Test
	public void testEarlyFailureLoggedWithCorrelationIdAndContextCleanedUp() {
		restExceptionHandler.setAccessLogger(recordingAccessLogger);
		restExceptionHandler.setErrorLogger(recordingErrorLogger);

		MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/users");
		request.addHeader("X-Correlation-Id", "corr-early-400");
		org.springframework.web.context.request.RequestContextHolder.setRequestAttributes(
				new ServletRequestAttributes(request));

		HttpMessageNotReadableException ex = new HttpMessageNotReadableException(
				"Bad JSON", new MockHttpInputMessage(new byte[0]));
		ProblemDetail detail = restExceptionHandler.handleException(ex);

		Assertions.assertEquals(HttpStatus.BAD_REQUEST.value(), detail.getStatus());
		Assertions.assertEquals(List.of("POST /api/users"), recordingAccessLogger.requests);
		Assertions.assertEquals(List.of("POST /api/users|400|invalid.payload"), recordingAccessLogger.responses);
		Assertions.assertEquals(List.of("corr-early-400"), recordingAccessLogger.correlationIds);
		Assertions.assertEquals(List.of("EX|400|invalid.payload"), recordingErrorLogger.errors);

		// RequestContext and MDC must be unbound after handling
		Assertions.assertNull(RequestContextHolder.getContextOrNull());
		Assertions.assertNull(MDC.get("transactionId"));
		Assertions.assertNull(MDC.get("correlationId"));
	}

	@Test
	public void testNoDuplicateLoggingWhenAlreadyLoggedByRestLoggingAspect() {
		restExceptionHandler.setAccessLogger(recordingAccessLogger);
		restExceptionHandler.setErrorLogger(recordingErrorLogger);

		MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/users/42");
		request.setAttribute(RestLoggingAspect.EXCEPTION_LOGGED_ATTRIBUTE, Boolean.TRUE);
		org.springframework.web.context.request.RequestContextHolder.setRequestAttributes(
				new ServletRequestAttributes(request));

		ProblemDetail detail = restExceptionHandler.handleApplicationException(new ResourceNotFoundException("user.not.found"));

		Assertions.assertEquals(HttpStatus.NOT_FOUND.value(), detail.getStatus());
		Assertions.assertTrue(recordingAccessLogger.requests.isEmpty(), "ACCESS_LOG must not be duplicated");
		Assertions.assertTrue(recordingAccessLogger.responses.isEmpty(), "ACCESS_LOG response must not be duplicated");
		Assertions.assertTrue(recordingErrorLogger.errors.isEmpty(), "ERROR_LOG must not be duplicated");
	}
}
