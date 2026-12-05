package org.ifolks.commons.rest.server.correlation;

import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.ifolks.commons.log.context.RequestChannels;
import org.ifolks.commons.log.context.RequestContext;
import org.ifolks.commons.log.context.RequestContextHolder;
import org.ifolks.commons.log.logger.AccessLogger;
import org.ifolks.commons.log.logger.ErrorLogger;
import org.ifolks.commons.rest.server.aspect.logging.RestLoggingAspect;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * High-precedence Servlet filter binding the iFolks {@link RequestContext} and SLF4J {@code MDC}
 * ({@code transactionId}, {@code correlationId}, {@code channel=HTTP_REST}) across all Servlet
 * dispatches ({@code REQUEST}, {@code ASYNC}, {@code ERROR}), and guaranteeing {@code ACCESS_LOG}
 * (plus {@code ERROR_LOG} on uncaught filter failures) when a request completes outside
 * {@link RestLoggingAspect} or {@link org.ifolks.commons.rest.server.exception.RestExceptionHandler}.
 *
 * @author Nicolas Thibault
 */
public class RestRequestContextFilter extends OncePerRequestFilter implements Ordered {

	/**
	 * Request attribute storing the epoch timestamp (in milliseconds) at which request processing started.
	 */
	public static final String START_TIME_ATTRIBUTE = RestRequestContextFilter.class.getName() + ".START_TIME";

	/**
	 * Request attribute preserving the generated {@code transactionId} across {@code ASYNC} and {@code ERROR} dispatches.
	 */
	public static final String TRANSACTION_ID_ATTRIBUTE = RestRequestContextFilter.class.getName() + ".TRANSACTION_ID";

	/**
	 * Request attribute preserving the resolved {@code correlationId} across {@code ASYNC} and {@code ERROR} dispatches.
	 */
	public static final String CORRELATION_ID_ATTRIBUTE = RestRequestContextFilter.class.getName() + ".CORRELATION_ID";

	private static final Pattern AUTH_ERROR_PATTERN = Pattern.compile("(?:^|[\\s,])error=\"([^\"]+)\"");
	private static final Pattern AUTH_ERROR_DESC_PATTERN = Pattern.compile("(?:^|[\\s,])error_description=\"([^\"]+)\"");

	private AccessLogger accessLogger;
	private ErrorLogger errorLogger;
	private int order = Ordered.HIGHEST_PRECEDENCE;
	private List<String> correlationIdHeaders = RestCorrelationIdResolver.DEFAULT_HEADERS;
	private String responseCorrelationHeader = RestCorrelationIdResolver.HEADER_X_CORRELATION_ID;

	public RestRequestContextFilter() {
	}

	public RestRequestContextFilter(AccessLogger accessLogger) {
		this.accessLogger = Objects.requireNonNull(accessLogger, "accessLogger must not be null");
	}

	public RestRequestContextFilter(AccessLogger accessLogger, ErrorLogger errorLogger) {
		this.accessLogger = Objects.requireNonNull(accessLogger, "accessLogger must not be null");
		this.errorLogger = Objects.requireNonNull(errorLogger, "errorLogger must not be null");
	}

	public void setAccessLogger(AccessLogger accessLogger) {
		this.accessLogger = accessLogger;
	}

	public void setErrorLogger(ErrorLogger errorLogger) {
		this.errorLogger = errorLogger;
	}

	@Override
	public int getOrder() {
		return order;
	}

	public void setOrder(int order) {
		this.order = order;
	}

	public void setCorrelationIdHeaders(List<String> correlationIdHeaders) {
		if (correlationIdHeaders != null && !correlationIdHeaders.isEmpty()) {
			this.correlationIdHeaders = List.copyOf(correlationIdHeaders);
		}
	}

	/**
	 * Configures the HTTP response header used to echo the resolved {@code correlationId} back to the caller.
	 * Pass {@code null} or blank to disable echoing the header.
	 */
	public void setResponseCorrelationHeader(String responseCorrelationHeader) {
		this.responseCorrelationHeader = responseCorrelationHeader;
	}

	@Override
	protected boolean shouldNotFilterErrorDispatch() {
		return false;
	}

	@Override
	protected boolean shouldNotFilterAsyncDispatch() {
		return false;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
			throws ServletException, IOException {

		if (request.getAttribute(START_TIME_ATTRIBUTE) == null) {
			request.setAttribute(START_TIME_ATTRIBUTE, System.currentTimeMillis());
		}

		boolean boundContext = false;
		if (RequestContextHolder.getContextOrNull() == null) {
			String transactionId = resolveOrCreateTransactionId(request);
			String correlationId = resolveOrCreateCorrelationId(request, transactionId);

			if (responseCorrelationHeader != null && !responseCorrelationHeader.isBlank()
					&& !response.containsHeader(responseCorrelationHeader)) {
				response.setHeader(responseCorrelationHeader, correlationId);
			}

			RequestContextHolder.bind(new RequestContext(transactionId, correlationId, RequestChannels.HTTP_REST));
			boundContext = true;
		}

		try {
			filterChain.doFilter(request, response);
			if (!request.isAsyncStarted()) {
				logUntracedResponseIfNeeded(request, response);
			}
		} catch (Exception ex) {
			logUncaughtFilterException(request, ex);
			throw ex;
		} finally {
			if (boundContext) {
				RequestContextHolder.unbind();
			}
		}
	}

	private String resolveOrCreateTransactionId(HttpServletRequest request) {
		if (request.getAttribute(TRANSACTION_ID_ATTRIBUTE) instanceof String existing && !existing.isEmpty()) {
			return existing;
		}
		String created = UUID.randomUUID().toString();
		request.setAttribute(TRANSACTION_ID_ATTRIBUTE, created);
		return created;
	}

	private String resolveOrCreateCorrelationId(HttpServletRequest request, String transactionId) {
		if (request.getAttribute(CORRELATION_ID_ATTRIBUTE) instanceof String existing && !existing.isEmpty()) {
			return existing;
		}
		String resolved = RestCorrelationIdResolver.resolve(request, correlationIdHeaders);
		if (resolved == null || resolved.isEmpty()) {
			resolved = transactionId;
		}
		request.setAttribute(CORRELATION_ID_ATTRIBUTE, resolved);
		return resolved;
	}

	private void logUntracedResponseIfNeeded(HttpServletRequest request, HttpServletResponse response) {
		if (accessLogger == null && errorLogger == null) {
			return;
		}
		if (Boolean.TRUE.equals(request.getAttribute(RestLoggingAspect.RESPONSE_LOGGED_ATTRIBUTE))) {
			return;
		}

		String transactionType = resolveTransactionType(request);
		if (accessLogger != null && !Boolean.TRUE.equals(request.getAttribute(RestLoggingAspect.REQUEST_LOGGED_ATTRIBUTE))) {
			accessLogger.logRequest(transactionType, null);
			request.setAttribute(RestLoggingAspect.REQUEST_LOGGED_ATTRIBUTE, Boolean.TRUE);
		}

		long elapsedTime = resolveElapsedTime(request);
		int statusCode = response.getStatus();
		HttpStatus resolvedStatus = HttpStatus.resolve(statusCode);
		String statusValue = String.valueOf(statusCode);

		String authDetail = extractAuthenticateFailureDetail(response);
		String statusLabel = (authDetail != null)
				? authDetail
				: ((resolvedStatus != null) ? resolvedStatus.getReasonPhrase() : statusValue);

		if (accessLogger != null) {
			accessLogger.logResponse(transactionType, null, elapsedTime, statusValue, statusLabel);
		}
		if (statusCode >= 500 && errorLogger != null
				&& request.getAttribute(RequestDispatcher.ERROR_EXCEPTION) instanceof Exception containerEx) {
			String errorLabel = (containerEx.getMessage() != null && !containerEx.getMessage().isBlank())
					? containerEx.getMessage()
					: statusLabel;
			errorLogger.logException(containerEx, statusValue, errorLabel);
		}

		request.setAttribute(RestLoggingAspect.RESPONSE_LOGGED_ATTRIBUTE, Boolean.TRUE);
	}

	private void logUncaughtFilterException(HttpServletRequest request, Exception ex) {
		if (accessLogger == null && errorLogger == null) {
			return;
		}
		if (Boolean.TRUE.equals(request.getAttribute(RestLoggingAspect.RESPONSE_LOGGED_ATTRIBUTE))) {
			return;
		}

		Exception target = (ex instanceof ServletException se && se.getRootCause() instanceof Exception cause)
				? cause
				: ex;
		String transactionType = resolveTransactionType(request);
		long elapsedTime = resolveElapsedTime(request);
		String internalLabel = (target.getMessage() != null && !target.getMessage().isBlank())
				? target.getMessage()
				: HttpStatus.INTERNAL_SERVER_ERROR.getReasonPhrase();

		if (accessLogger != null) {
			if (!Boolean.TRUE.equals(request.getAttribute(RestLoggingAspect.REQUEST_LOGGED_ATTRIBUTE))) {
				accessLogger.logRequest(transactionType, null);
				request.setAttribute(RestLoggingAspect.REQUEST_LOGGED_ATTRIBUTE, Boolean.TRUE);
			}
			accessLogger.logResponse(transactionType, null, elapsedTime, "500", internalLabel);
		}
		if (errorLogger != null) {
			errorLogger.logException(target, "500", internalLabel);
		}

		request.setAttribute(RestLoggingAspect.RESPONSE_LOGGED_ATTRIBUTE, Boolean.TRUE);
	}

	static String extractAuthenticateFailureDetail(HttpServletResponse response) {
		String header = response.getHeader(HttpHeaders.WWW_AUTHENTICATE);
		if (header == null || header.isBlank()) {
			return null;
		}
		Matcher errorMatcher = AUTH_ERROR_PATTERN.matcher(header);
		Matcher descMatcher = AUTH_ERROR_DESC_PATTERN.matcher(header);
		String error = errorMatcher.find() ? errorMatcher.group(1).trim() : null;
		String description = descMatcher.find() ? descMatcher.group(1).trim() : null;

		boolean hasError = error != null && !error.isEmpty();
		boolean hasDesc = description != null && !description.isEmpty();
		if (hasError && hasDesc) {
			return error + ": " + description;
		}
		if (hasDesc) {
			return description;
		}
		if (hasError) {
			return error;
		}
		return null;
	}

	private static String resolveTransactionType(HttpServletRequest request) {
		Object txType = request.getAttribute(RestLoggingAspect.TRANSACTION_TYPE_ATTRIBUTE);
		if (txType instanceof String txName && !txName.isEmpty()) {
			return txName;
		}
		Object originalErrorUri = request.getAttribute(RequestDispatcher.ERROR_REQUEST_URI);
		if (originalErrorUri instanceof String errorUri && !errorUri.isEmpty()) {
			return request.getMethod() + " " + errorUri;
		}
		return request.getMethod() + " " + request.getRequestURI();
	}

	private static long resolveElapsedTime(HttpServletRequest request) {
		if (request.getAttribute(START_TIME_ATTRIBUTE) instanceof Long start) {
			return Math.max(0L, System.currentTimeMillis() - start);
		}
		return 0L;
	}
}
