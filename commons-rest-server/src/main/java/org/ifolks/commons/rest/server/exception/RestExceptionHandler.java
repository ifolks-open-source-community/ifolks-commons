package org.ifolks.commons.rest.server.exception;

import java.util.Objects;

import org.ifolks.commons.api.exception.ApplicationException;
import org.ifolks.commons.api.exception.TechnicalError;
import org.ifolks.commons.log.context.RequestChannels;
import org.ifolks.commons.log.logger.AccessLogger;
import org.ifolks.commons.log.logger.ErrorLogger;
import org.ifolks.commons.rest.server.aspect.logging.RestLoggingAspect;
import org.ifolks.commons.rest.server.correlation.RestRequestContextFilter;
import org.springframework.beans.TypeMismatchException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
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
 * standardize domain and MVC REST errors as RFC 9457 {@link ProblemDetail} responses and log them
 * into {@code ACCESS_LOG} and {@code ERROR_LOG}.
 * <p>
 * Spring Security exceptions (such as method-level {@code AccessDeniedException},
 * {@code AuthorizationDeniedException}, or {@code AuthenticationException}) are intentionally
 * rethrown untouched so they propagate out of {@code DispatcherServlet} to Spring Security's native
 * {@code ExceptionTranslationFilter} (preserving RFC 6750 {@code WWW-Authenticate} headers and
 * anonymous-401 vs authenticated-403 semantics, while {@link RestRequestContextFilter} completes
 * {@code ACCESS_LOG}).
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
		logHandledException(ex, status, ex.getMessage(), request);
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

	@ExceptionHandler(Exception.class)
	public ResponseEntity<Object> handleUnexpectedException(Exception ex, WebRequest request) throws Exception {
		if (isSpringSecurityException(ex)) {
			throw ex;
		}
		return buildAndLog(ex, HttpStatus.INTERNAL_SERVER_ERROR, TechnicalError.ERROR_UNKNOWN,
				TechnicalError.class.getName(), request);
	}

	/**
	 * Records {@code ACCESS_LOG} ({@code REQUEST} if not yet emitted + {@code RESPONSE}) and
	 * {@code ERROR_LOG} for an exception handled by a REST controller advice.
	 * <p>
	 * Exposed publicly so protocol-specific {@code @RestControllerAdvice} beans (for example,
	 * RFC 6749 OAuth2 token endpoints returning {@code {"error", "error_description"}} instead of
	 * RFC 9457 {@link ProblemDetail}) can record correlated telemetry in a single call.
	 */
	public void logHandledException(Exception ex, HttpStatusCode statusCode, String clientDetail, WebRequest webRequest) {
		HttpStatus status = resolveHttpStatus(statusCode);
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

		if (servletRequest != null) {
			servletRequest.setAttribute(RestLoggingAspect.RESPONSE_LOGGED_ATTRIBUTE, Boolean.TRUE);
		}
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

		logHandledException(ex, status, mapping.detail(), request);
		return super.handleExceptionInternal(ex, problemDetail, headers, status, request);
	}

	private ResponseEntity<Object> buildAndLog(
			Exception ex, HttpStatus status, String detail, String exceptionName, WebRequest request) {
		if (isResponseCommitted(request)) {
			return super.handleExceptionInternal(ex, null, HttpHeaders.EMPTY, status, request);
		}
		ProblemDetail problemDetail = buildProblemDetail(status, detail, exceptionName);
		logHandledException(ex, status, detail, request);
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

	static boolean isSpringSecurityException(Throwable ex) {
		Class<?> clazz = (ex != null) ? ex.getClass() : null;
		while (clazz != null && clazz != Object.class) {
			String name = clazz.getName();
			if ("org.springframework.security.access.AccessDeniedException".equals(name)
					|| "org.springframework.security.authorization.AuthorizationDeniedException".equals(name)
					|| "org.springframework.security.core.AuthenticationException".equals(name)) {
				return true;
			}
			clazz = clazz.getSuperclass();
		}
		return false;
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
