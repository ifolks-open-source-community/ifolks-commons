package org.ifolks.commons.rest.exception;

import java.util.List;
import java.util.UUID;

import org.ifolks.commons.api.exception.ApplicationException;
import org.ifolks.commons.api.exception.TechnicalError;
import org.ifolks.commons.api.exception.repository.ObjectNotFoundException;
import org.ifolks.commons.api.exception.repository.ResourceNotFoundException;
import org.ifolks.commons.api.exception.state.InvalidStateException;
import org.ifolks.commons.log.context.RequestChannels;
import org.ifolks.commons.log.context.RequestContext;
import org.ifolks.commons.log.logger.AccessLogger;
import org.ifolks.commons.log.logger.ErrorLogger;
import org.ifolks.commons.rest.aspect.correlation.RestCorrelationIdResolver;
import org.ifolks.commons.rest.aspect.logging.RestLoggingAspect;
import org.ifolks.commons.rest.exception.RestExceptionMapping.RestErrorDescriptor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;

/**
 * Centralized REST exception handler translating exceptions into RFC 7807 {@link ProblemDetail}
 * responses and ensuring early failures (occurring before {@link RestLoggingAspect} runs) are
 * traced in {@code ACCESS_LOG} and {@code ERROR_LOG} without duplicating logs for controller-level
 * exceptions already handled by {@link RestLoggingAspect}.
 *
 * @author Nicolas Thibault
 */
@ControllerAdvice
public class RestExceptionHandler {

	private static final Logger classLogger = LoggerFactory.getLogger(RestExceptionHandler.class);

	private boolean printErrorStackInRootLogger = true;
	private AccessLogger accessLogger;
	private ErrorLogger errorLogger;
	private List<String> correlationIdHeaders = RestCorrelationIdResolver.DEFAULT_HEADERS;

	public void setPrintErrorStackInRootLogger(boolean printErrorStackInRootLogger) {
		this.printErrorStackInRootLogger = printErrorStackInRootLogger;
	}

	public void setAccessLogger(AccessLogger accessLogger) {
		this.accessLogger = accessLogger;
	}

	public void setErrorLogger(ErrorLogger errorLogger) {
		this.errorLogger = errorLogger;
	}

	public void setCorrelationIdHeaders(List<String> correlationIdHeaders) {
		if (correlationIdHeaders != null && !correlationIdHeaders.isEmpty()) {
			this.correlationIdHeaders = List.copyOf(correlationIdHeaders);
		}
	}

	private ProblemDetail createProblemDetail(HttpStatus status, String detail, String exceptionClassName) {
		ProblemDetail problemDetail = ProblemDetail.forStatusAndDetail(status, detail);
		problemDetail.setTitle(status.getReasonPhrase());
		problemDetail.setProperty("exception", exceptionClassName);
		return problemDetail;
	}

	private ProblemDetail processException(Exception e) {
		RestErrorDescriptor descriptor = RestExceptionMapping.resolve(e);
		logIfNotAlreadyLoggedByAspect(e, descriptor);
		return createProblemDetail(descriptor.status(), descriptor.detail(), descriptor.exceptionName());
	}

	private void logIfNotAlreadyLoggedByAspect(Exception e, RestErrorDescriptor descriptor) {
		HttpServletRequest request = getCurrentHttpRequest();
		if (request != null && Boolean.TRUE.equals(request.getAttribute(RestLoggingAspect.EXCEPTION_LOGGED_ATTRIBUTE))) {
			return;
		}

		if (accessLogger == null && errorLogger == null) {
			if (printErrorStackInRootLogger) {
				classLogger.error(e.getMessage(), e);
			}
			return;
		}

		boolean createdContext = false;
		if (org.ifolks.commons.log.context.RequestContextHolder.getContextOrNull() == null) {
			String transactionId = UUID.randomUUID().toString();
			String correlationId = RestCorrelationIdResolver.resolve(request, correlationIdHeaders);
			if (correlationId == null || correlationId.isEmpty()) {
				correlationId = transactionId;
			}
			org.ifolks.commons.log.context.RequestContextHolder.bind(
					new RequestContext(transactionId, correlationId, RequestChannels.HTTP_REST));
			createdContext = true;
		}

		try {
			String statusCode = String.valueOf(descriptor.status().value());
			String transactionType = (request != null)
					? request.getMethod() + " " + request.getRequestURI()
					: RequestChannels.HTTP_REST.name();

			if (accessLogger != null) {
				accessLogger.logRequest(transactionType, null);
				accessLogger.logResponse(transactionType, null, 0L, statusCode, descriptor.detail());
			}

			if (errorLogger != null) {
				if (e instanceof ApplicationException appEx) {
					errorLogger.logApplicationException(appEx);
				} else {
					errorLogger.logException(e, statusCode, descriptor.detail());
				}
			} else if (printErrorStackInRootLogger) {
				classLogger.error(e.getMessage(), e);
			}

			if (request != null) {
				request.setAttribute(RestLoggingAspect.EXCEPTION_LOGGED_ATTRIBUTE, Boolean.TRUE);
			}
		} finally {
			if (createdContext) {
				org.ifolks.commons.log.context.RequestContextHolder.unbind();
			}
		}
	}

	private HttpServletRequest getCurrentHttpRequest() {
		RequestAttributes attributes = org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
		if (attributes instanceof ServletRequestAttributes servletAttributes) {
			return servletAttributes.getRequest();
		}
		return null;
	}

	@ResponseStatus(value = HttpStatus.UNAUTHORIZED)
	@ExceptionHandler(AuthenticationException.class)
	public @ResponseBody ProblemDetail handleAuthenticationException(AuthenticationException e) {
		return processException(e);
	}

	@ResponseStatus(value = HttpStatus.FORBIDDEN)
	@ExceptionHandler(AccessDeniedException.class)
	public @ResponseBody ProblemDetail handleApplicationException(AccessDeniedException e) {
		return processException(e);
	}

	@ResponseStatus(value = HttpStatus.BAD_REQUEST)
	@ExceptionHandler(ObjectNotFoundException.class)
	public @ResponseBody ProblemDetail handleApplicationException(ObjectNotFoundException e) {
		return processException(e);
	}

	@ResponseStatus(value = HttpStatus.NOT_FOUND)
	@ExceptionHandler(ResourceNotFoundException.class)
	public @ResponseBody ProblemDetail handleApplicationException(ResourceNotFoundException e) {
		return processException(e);
	}

	@ResponseStatus(value = HttpStatus.CONFLICT)
	@ExceptionHandler(InvalidStateException.class)
	public @ResponseBody ProblemDetail handleApplicationException(InvalidStateException e) {
		return processException(e);
	}

	@ResponseStatus(value = HttpStatus.INTERNAL_SERVER_ERROR)
	@ExceptionHandler(ApplicationException.class)
	public @ResponseBody ProblemDetail handleApplicationException(ApplicationException e) {
		return processException(e);
	}

	@ResponseStatus(value = HttpStatus.BAD_REQUEST)
	@ExceptionHandler(HttpMessageNotReadableException.class)
	public @ResponseBody ProblemDetail handleException(HttpMessageNotReadableException e) {
		return processException(e);
	}

	@ResponseStatus(value = HttpStatus.BAD_REQUEST)
	@ExceptionHandler(MethodArgumentNotValidException.class)
	public @ResponseBody ProblemDetail handleException(MethodArgumentNotValidException e) {
		return processException(e);
	}

	@ResponseStatus(value = HttpStatus.BAD_REQUEST)
	@ExceptionHandler(HandlerMethodValidationException.class)
	public @ResponseBody ProblemDetail handleException(HandlerMethodValidationException e) {
		return processException(e);
	}

	@ResponseStatus(value = HttpStatus.BAD_REQUEST)
	@ExceptionHandler(ConstraintViolationException.class)
	public @ResponseBody ProblemDetail handleException(ConstraintViolationException e) {
		return processException(e);
	}

	@ResponseStatus(value = HttpStatus.BAD_REQUEST)
	@ExceptionHandler(MissingServletRequestParameterException.class)
	public @ResponseBody ProblemDetail handleException(MissingServletRequestParameterException e) {
		return processException(e);
	}

	@ResponseStatus(value = HttpStatus.BAD_REQUEST)
	@ExceptionHandler(MissingRequestHeaderException.class)
	public @ResponseBody ProblemDetail handleException(MissingRequestHeaderException e) {
		return processException(e);
	}

	@ResponseStatus(value = HttpStatus.BAD_REQUEST)
	@ExceptionHandler(MethodArgumentTypeMismatchException.class)
	public @ResponseBody ProblemDetail handleException(MethodArgumentTypeMismatchException e) {
		return processException(e);
	}

	@ResponseStatus(value = HttpStatus.INTERNAL_SERVER_ERROR)
	@ExceptionHandler(Exception.class)
	public @ResponseBody ProblemDetail handleException(Exception e) {
		return processException(e);
	}
}
