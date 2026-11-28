package org.ifolks.commons.rest.exception;

import org.ifolks.commons.api.exception.ApplicationException;
import org.ifolks.commons.api.exception.TechnicalError;
import org.ifolks.commons.api.exception.repository.ObjectNotFoundException;
import org.ifolks.commons.api.exception.repository.ResourceNotFoundException;
import org.ifolks.commons.api.exception.state.InvalidStateException;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import jakarta.validation.ConstraintViolationException;

/**
 * Single source of truth mapping Java exceptions to HTTP status, ProblemDetail detail label,
 * and public exception identifier across {@link RestExceptionHandler} and
 * {@link org.ifolks.commons.rest.aspect.logging.RestLoggingAspect}.
 */
public final class RestExceptionMapping {

	public record RestErrorDescriptor(HttpStatus status, String detail, String exceptionName) {
	}

	private RestExceptionMapping() {
	}

	public static RestErrorDescriptor resolve(Exception e) {
		if (e instanceof ObjectNotFoundException) {
			return new RestErrorDescriptor(HttpStatus.BAD_REQUEST, e.getMessage(), e.getClass().getName());
		}
		if (e instanceof ResourceNotFoundException) {
			return new RestErrorDescriptor(HttpStatus.NOT_FOUND, e.getMessage(), e.getClass().getName());
		}
		if (e instanceof InvalidStateException) {
			return new RestErrorDescriptor(HttpStatus.CONFLICT, e.getMessage(), e.getClass().getName());
		}
		if (e instanceof ApplicationException appEx) {
			HttpStatus status = parseStatusOrDefault(appEx.getHttpErrorCode(), HttpStatus.INTERNAL_SERVER_ERROR);
			return new RestErrorDescriptor(status, appEx.getMessage(), appEx.getClass().getName());
		}
		if (e instanceof HttpMessageNotReadableException) {
			return new RestErrorDescriptor(HttpStatus.BAD_REQUEST, "invalid.payload", "HttpMessageNotReadableException");
		}
		if (e instanceof MethodArgumentNotValidException
				|| e instanceof HandlerMethodValidationException
				|| e instanceof ConstraintViolationException
				|| e instanceof MethodArgumentTypeMismatchException) {
			return new RestErrorDescriptor(HttpStatus.BAD_REQUEST, "invalid.arguments", "InvalidArgumentException");
		}
		if (e instanceof MissingServletRequestParameterException
				|| e instanceof MissingRequestHeaderException) {
			return new RestErrorDescriptor(HttpStatus.BAD_REQUEST, "missing.parameter", e.getClass().getSimpleName());
		}
		if (e instanceof AuthenticationException) {
			return new RestErrorDescriptor(HttpStatus.UNAUTHORIZED, "unauthorized", "AuthenticationException");
		}
		if (e instanceof AccessDeniedException) {
			return new RestErrorDescriptor(HttpStatus.FORBIDDEN, "access.denied", "AccessDeniedException");
		}
		return new RestErrorDescriptor(HttpStatus.INTERNAL_SERVER_ERROR, TechnicalError.ERROR_UNKNOWN, TechnicalError.class.getName());
	}

	private static HttpStatus parseStatusOrDefault(String httpErrorCode, HttpStatus fallback) {
		if (httpErrorCode == null || httpErrorCode.isBlank()) {
			return fallback;
		}
		try {
			HttpStatus resolved = HttpStatus.resolve(Integer.parseInt(httpErrorCode.trim()));
			return resolved != null ? resolved : fallback;
		} catch (NumberFormatException ex) {
			return fallback;
		}
	}
}
