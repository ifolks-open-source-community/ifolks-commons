package org.ifolks.commons.rest.exception;

import java.util.Objects;

import org.ifolks.commons.api.exception.ApplicationException;
import org.ifolks.commons.api.exception.TechnicalError;
import org.ifolks.commons.log.context.RequestChannels;
import org.ifolks.commons.log.logger.AccessLogger;
import org.ifolks.commons.log.logger.ErrorLogger;
import org.ifolks.commons.rest.aspect.logging.RestLoggingAspect;
import org.ifolks.commons.rest.correlation.RestRequestContextFilter;
import org.springframework.beans.TypeMismatchException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.method.MethodValidationException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;

/**
 * Centralized Spring MVC exception handler extending {@link ResponseEntityExceptionHandler} to
 * standardize all REST errors as RFC 9457 {@link ProblemDetail} responses and serve as the single
 * place logging REST failures into {@code ACCESS_LOG} and {@code ERROR_LOG}.
 * <p>
 * Standard Spring MVC exceptions (400 binding/validation/payload, 404 unknown route, 405, 406,
 * 413, 415, etc.) are inherited from {@link ResponseEntityExceptionHandler} along with their
 * protocol headers (e.g. {@code Allow}, {@code Accept}) and normalized through
 * {@link #handleExceptionInternal}.
 *
 * @author Nicolas Thibault
 */
@RestControllerAdvice
public class RestExceptionHandler extends ResponseEntityExceptionHandler {

	private final AccessLogger accessLogger;
	private final ErrorLogger errorLogger;

	public RestExceptionHandler(AccessLogger accessLogger, ErrorLogger errorLogger) {
		this.accessLogger = Objects.requireNonNull(accessLogger, "accessLogger must not be null");
		this.errorLogger = Objects.requireNonNull(errorLogger, "errorLogger must not be null");
	}

	@ExceptionHandler(ApplicationException.class)
	public ResponseEntity<Object> handleApplicationException(ApplicationException ex, WebRequest request) {
		HttpStatus status = parseStatusOrDefault(ex.getHttpErrorCode(), HttpStatus.INTERNAL_SERVER_ERROR);
		ProblemDetail problemDetail = buildProblemDetail(status, ex.getMessage(), ex.getClass().getName());
		logError(ex, status, ex.getMessage(), request);
		return super.handleExceptionInternal(ex, problemDetail, HttpHeaders.EMPTY, status, request);
	}

	@ExceptionHandler(ConstraintViolationException.class)
	public ResponseEntity<Object> handleConstraintViolationException(ConstraintViolationException ex, WebRequest request) {
		return buildAndLog(ex, HttpStatus.BAD_REQUEST, "invalid.arguments", "InvalidArgumentException", request);
	}

	@ExceptionHandler(DataIntegrityViolationException.class)
	public ResponseEntity<Object> handleDataIntegrityViolationException(DataIntegrityViolationException ex, WebRequest request) {
		return buildAndLog(ex, HttpStatus.CONFLICT, "data.integrity.violation", "DataIntegrityViolationException", request);
	}

	@ExceptionHandler(OptimisticLockingFailureException.class)
	public ResponseEntity<Object> handleOptimisticLockingFailureException(OptimisticLockingFailureException ex, WebRequest request) {
		return buildAndLog(ex, HttpStatus.CONFLICT, "concurrent.modification", "OptimisticLockingFailureException", request);
	}

	@ExceptionHandler(AuthenticationException.class)
	public ResponseEntity<Object> handleAuthenticationException(AuthenticationException ex, WebRequest request) {
		return buildAndLog(ex, HttpStatus.UNAUTHORIZED, "unauthorized", "AuthenticationException", request);
	}

	@ExceptionHandler(AccessDeniedException.class)
	public ResponseEntity<Object> handleAccessDeniedException(AccessDeniedException ex, WebRequest request) {
		return buildAndLog(ex, HttpStatus.FORBIDDEN, "access.denied", "AccessDeniedException", request);
	}

	@ExceptionHandler(Exception.class)
	public ResponseEntity<Object> handleUnexpectedException(Exception ex, WebRequest request) {
		return buildAndLog(ex, HttpStatus.INTERNAL_SERVER_ERROR, TechnicalError.ERROR_UNKNOWN,
				TechnicalError.class.getName(), request);
	}

	@Override
	protected ResponseEntity<Object> handleExceptionInternal(
			Exception ex, Object body, HttpHeaders headers, HttpStatusCode statusCode, WebRequest request) {

		if (isResponseCommitted(request)) {
			return super.handleExceptionInternal(ex, body, headers, statusCode, request);
		}

		HttpStatus status = resolveHttpStatus(statusCode);
		StandardErrorMapping mapping = mapStandardSpringException(ex, status);
		ProblemDetail problemDetail = (body instanceof ProblemDetail existing)
				? existing
				: ProblemDetail.forStatus(status);
		problemDetail.setStatus(status.value());
		problemDetail.setTitle(status.getReasonPhrase());
		problemDetail.setDetail(mapping.detail());
		problemDetail.setProperty("exception", mapping.exceptionName());

		logError(ex, status, mapping.detail(), request);
		return super.handleExceptionInternal(ex, problemDetail, headers, status, request);
	}

	private ResponseEntity<Object> buildAndLog(
			Exception ex, HttpStatus status, String detail, String exceptionName, WebRequest request) {
		if (isResponseCommitted(request)) {
			return super.handleExceptionInternal(ex, null, HttpHeaders.EMPTY, status, request);
		}
		ProblemDetail problemDetail = buildProblemDetail(status, detail, exceptionName);
		logError(ex, status, detail, request);
		return super.handleExceptionInternal(ex, problemDetail, HttpHeaders.EMPTY, status, request);
	}

	private ProblemDetail buildProblemDetail(HttpStatus status, String detail, String exceptionName) {
		ProblemDetail problemDetail = ProblemDetail.forStatusAndDetail(status, detail);
		problemDetail.setTitle(status.getReasonPhrase());
		problemDetail.setProperty("exception", exceptionName);
		return problemDetail;
	}

	private StandardErrorMapping mapStandardSpringException(Exception ex, HttpStatus status) {
		if (status.is5xxServerError()) {
			return new StandardErrorMapping(TechnicalError.ERROR_UNKNOWN, TechnicalError.class.getName());
		}
		if (ex instanceof HttpMessageNotReadableException) {
			return new StandardErrorMapping("invalid.payload", "HttpMessageNotReadableException");
		}
		if (ex instanceof MethodArgumentNotValidException
				|| ex instanceof HandlerMethodValidationException
				|| ex instanceof TypeMismatchException
				|| ex instanceof MethodValidationException) {
			return new StandardErrorMapping("invalid.arguments", "InvalidArgumentException");
		}
		if (ex instanceof MissingServletRequestParameterException
				|| ex instanceof MissingServletRequestPartException
				|| ex instanceof ServletRequestBindingException) {
			return new StandardErrorMapping("missing.parameter", ex.getClass().getSimpleName());
		}
		if (ex instanceof NoResourceFoundException || ex instanceof NoHandlerFoundException) {
			return new StandardErrorMapping("resource.not.found", ex.getClass().getSimpleName());
		}
		if (ex instanceof HttpRequestMethodNotSupportedException) {
			return new StandardErrorMapping("method.not.allowed", ex.getClass().getSimpleName());
		}
		if (ex instanceof HttpMediaTypeNotSupportedException) {
			return new StandardErrorMapping("unsupported.media.type", ex.getClass().getSimpleName());
		}
		if (ex instanceof HttpMediaTypeNotAcceptableException) {
			return new StandardErrorMapping("not.acceptable", ex.getClass().getSimpleName());
		}
		if (ex instanceof MaxUploadSizeExceededException) {
			return new StandardErrorMapping("payload.too.large", ex.getClass().getSimpleName());
		}
		if (ex instanceof ResponseStatusException rse && rse.getReason() != null && !rse.getReason().isBlank()) {
			return new StandardErrorMapping(rse.getReason(), ex.getClass().getSimpleName());
		}
		return new StandardErrorMapping(status.name().toLowerCase().replace('_', '.'), ex.getClass().getSimpleName());
	}

	private void logError(Exception ex, HttpStatus status, String clientDetail, WebRequest webRequest) {
		HttpServletRequest servletRequest = resolveServletRequest(webRequest);
		String transactionType = resolveTransactionType(servletRequest);
		long elapsedTime = resolveElapsedTime(servletRequest);

		boolean requestAlreadyLogged = servletRequest != null
				&& Boolean.TRUE.equals(servletRequest.getAttribute(RestLoggingAspect.REQUEST_LOGGED_ATTRIBUTE));
		if (!requestAlreadyLogged) {
			accessLogger.logRequest(transactionType, null);
			if (servletRequest != null) {
				servletRequest.setAttribute(RestLoggingAspect.REQUEST_LOGGED_ATTRIBUTE, Boolean.TRUE);
			}
		}

		String statusValue = String.valueOf(status.value());
		if (ex instanceof ApplicationException appEx) {
			accessLogger.logResponse(transactionType, null, elapsedTime, statusValue, appEx.getMessage());
			errorLogger.logApplicationException(appEx);
		} else if (status.is5xxServerError()) {
			String internalLabel = (ex.getMessage() != null && !ex.getMessage().isBlank())
					? ex.getMessage()
					: clientDetail;
			accessLogger.logResponse(transactionType, null, elapsedTime, statusValue, internalLabel);
			errorLogger.logException(ex, statusValue, internalLabel);
		} else {
			accessLogger.logResponse(transactionType, null, elapsedTime, statusValue, clientDetail);
			errorLogger.logException(ex, statusValue, clientDetail);
		}
	}

	private HttpServletRequest resolveServletRequest(WebRequest webRequest) {
		if (webRequest instanceof ServletWebRequest servletWebRequest) {
			return servletWebRequest.getRequest();
		}
		RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
		if (attributes instanceof ServletRequestAttributes servletAttributes) {
			return servletAttributes.getRequest();
		}
		return null;
	}

	private String resolveTransactionType(HttpServletRequest request) {
		if (request != null) {
			Object txType = request.getAttribute(RestLoggingAspect.TRANSACTION_TYPE_ATTRIBUTE);
			if (txType instanceof String txName && !txName.isEmpty()) {
				return txName;
			}
			return request.getMethod() + " " + request.getRequestURI();
		}
		return RequestChannels.HTTP_REST.name();
	}

	private long resolveElapsedTime(HttpServletRequest request) {
		if (request != null && request.getAttribute(RestRequestContextFilter.START_TIME_ATTRIBUTE) instanceof Long start) {
			return Math.max(0L, System.currentTimeMillis() - start);
		}
		return 0L;
	}

	private boolean isResponseCommitted(WebRequest request) {
		return request instanceof ServletWebRequest servletWebRequest
				&& servletWebRequest.getResponse() != null
				&& servletWebRequest.getResponse().isCommitted();
	}

	private static HttpStatus resolveHttpStatus(HttpStatusCode statusCode) {
		if (statusCode instanceof HttpStatus httpStatus) {
			return httpStatus;
		}
		HttpStatus resolved = HttpStatus.resolve(statusCode.value());
		return resolved != null ? resolved : HttpStatus.INTERNAL_SERVER_ERROR;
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

	private record StandardErrorMapping(String detail, String exceptionName) {
	}
}
