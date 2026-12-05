package org.ifolks.commons.rest.server.correlation;

import java.util.List;

import org.ifolks.commons.log.context.CorrelationHeaders;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Resolves a distributed correlation ID from standard HTTP request headers, delegating header
 * definitions and validation rules to {@link CorrelationHeaders}.
 *
 * @author Nicolas Thibault
 */
public final class RestCorrelationIdResolver {

	public static final String HEADER_X_CORRELATION_ID = CorrelationHeaders.HEADER_X_CORRELATION_ID;
	public static final String HEADER_CORRELATION_ID = CorrelationHeaders.HEADER_CORRELATION_ID;
	public static final String HEADER_TRACEPARENT = CorrelationHeaders.HEADER_TRACEPARENT;

	public static final List<String> DEFAULT_HEADERS = CorrelationHeaders.DEFAULT_HTTP_HEADERS;

	private RestCorrelationIdResolver() {
	}

	public static String resolve(HttpServletRequest request) {
		return resolve(request, DEFAULT_HEADERS);
	}

	public static String resolve(HttpServletRequest request, List<String> headerNames) {
		if (request == null || headerNames == null || headerNames.isEmpty()) {
			return null;
		}
		for (String headerName : headerNames) {
			if (headerName == null || headerName.isBlank()) {
				continue;
			}
			String sanitized = CorrelationHeaders.sanitizeHeaderValue(headerName, request.getHeader(headerName));
			if (sanitized != null) {
				return sanitized;
			}
		}
		return null;
	}

	static String extractW3cTraceId(String traceparent) {
		return CorrelationHeaders.extractW3cTraceId(traceparent);
	}
}
