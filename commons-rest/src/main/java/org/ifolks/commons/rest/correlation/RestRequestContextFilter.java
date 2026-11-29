package org.ifolks.commons.rest.correlation;

import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import org.ifolks.commons.log.context.RequestChannels;
import org.ifolks.commons.log.context.RequestContext;
import org.ifolks.commons.log.context.RequestContextHolder;
import org.ifolks.commons.log.logger.AccessLogger;
import org.ifolks.commons.rest.aspect.logging.RestLoggingAspect;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * High-precedence Servlet filter binding the iFolks {@link RequestContext} and SLF4J {@code MDC}
 * ({@code transactionId}, {@code correlationId}, {@code channel=HTTP_REST}) for the entire HTTP
 * request lifecycle, and guaranteeing {@code ACCESS_LOG} completion when a request is short-circuited
 * outside {@link RestLoggingAspect} or {@link org.ifolks.commons.rest.exception.RestExceptionHandler}
 * (for example, Spring Security 401/403 filter rejections or protocol-specific controller advices).
 *
 * @author Nicolas Thibault
 */
public class RestRequestContextFilter extends OncePerRequestFilter implements Ordered {

	/**
	 * Request attribute storing the epoch timestamp (in milliseconds) at which request processing started.
	 */
	public static final String START_TIME_ATTRIBUTE = RestRequestContextFilter.class.getName() + ".START_TIME";

	private AccessLogger accessLogger;
	private int order = Ordered.HIGHEST_PRECEDENCE;
	private List<String> correlationIdHeaders = RestCorrelationIdResolver.DEFAULT_HEADERS;
	private String responseCorrelationHeader = RestCorrelationIdResolver.HEADER_X_CORRELATION_ID;

	public RestRequestContextFilter() {
	}

	public RestRequestContextFilter(AccessLogger accessLogger) {
		this.accessLogger = Objects.requireNonNull(accessLogger, "accessLogger must not be null");
	}

	public void setAccessLogger(AccessLogger accessLogger) {
		this.accessLogger = accessLogger;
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
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
			throws ServletException, IOException {

		if (request.getAttribute(START_TIME_ATTRIBUTE) == null) {
			request.setAttribute(START_TIME_ATTRIBUTE, System.currentTimeMillis());
		}

		boolean boundContext = false;
		if (RequestContextHolder.getContextOrNull() == null) {
			String transactionId = UUID.randomUUID().toString();
			String correlationId = RestCorrelationIdResolver.resolve(request, correlationIdHeaders);
			if (correlationId == null || correlationId.isEmpty()) {
				correlationId = transactionId;
			}

			if (responseCorrelationHeader != null && !responseCorrelationHeader.isBlank()
					&& !response.containsHeader(responseCorrelationHeader)) {
				response.setHeader(responseCorrelationHeader, correlationId);
			}

			RequestContextHolder.bind(new RequestContext(transactionId, correlationId, RequestChannels.HTTP_REST));
			boundContext = true;
		}

		try {
			filterChain.doFilter(request, response);
			logUntracedResponseIfNeeded(request, response);
		} finally {
			if (boundContext) {
				RequestContextHolder.unbind();
			}
		}
	}

	private void logUntracedResponseIfNeeded(HttpServletRequest request, HttpServletResponse response) {
		if (accessLogger == null) {
			return;
		}
		if (Boolean.TRUE.equals(request.getAttribute(RestLoggingAspect.RESPONSE_LOGGED_ATTRIBUTE))) {
			return;
		}

		String transactionType = resolveTransactionType(request);
		if (!Boolean.TRUE.equals(request.getAttribute(RestLoggingAspect.REQUEST_LOGGED_ATTRIBUTE))) {
			accessLogger.logRequest(transactionType, null);
			request.setAttribute(RestLoggingAspect.REQUEST_LOGGED_ATTRIBUTE, Boolean.TRUE);
		}

		long elapsedTime = resolveElapsedTime(request);
		int statusCode = response.getStatus();
		HttpStatus resolvedStatus = HttpStatus.resolve(statusCode);
		String statusValue = String.valueOf(statusCode);
		String statusLabel = (resolvedStatus != null) ? resolvedStatus.getReasonPhrase() : statusValue;

		accessLogger.logResponse(transactionType, null, elapsedTime, statusValue, statusLabel);
		request.setAttribute(RestLoggingAspect.RESPONSE_LOGGED_ATTRIBUTE, Boolean.TRUE);
	}

	private static String resolveTransactionType(HttpServletRequest request) {
		Object txType = request.getAttribute(RestLoggingAspect.TRANSACTION_TYPE_ATTRIBUTE);
		if (txType instanceof String txName && !txName.isEmpty()) {
			return txName;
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
