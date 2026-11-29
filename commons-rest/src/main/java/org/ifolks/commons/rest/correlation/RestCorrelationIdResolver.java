package org.ifolks.commons.rest.correlation;

import java.util.List;
import java.util.regex.Pattern;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Resolves a distributed correlation ID from standard HTTP request headers.
 * <p>
 * Default lookup priority:
 * <ol>
 * <li>{@code X-Correlation-Id} (de facto industry header, bounded to {@code ^[A-Za-z0-9._:-]{1,128}$})</li>
 * <li>{@code Correlation-Id} (legacy header, bounded to {@code ^[A-Za-z0-9._:-]{1,128}$})</li>
 * <li>{@code traceparent} (W3C Trace Context: extracts the 32-hex {@code trace-id})</li>
 * </ol>
 *
 * @author Nicolas Thibault
 */
public final class RestCorrelationIdResolver {

	public static final String HEADER_X_CORRELATION_ID = "X-Correlation-Id";
	public static final String HEADER_CORRELATION_ID = "Correlation-Id";
	public static final String HEADER_TRACEPARENT = "traceparent";

	public static final List<String> DEFAULT_HEADERS = List.of(
			HEADER_X_CORRELATION_ID,
			HEADER_CORRELATION_ID,
			HEADER_TRACEPARENT);

	private static final Pattern SAFE_CORRELATION_ID_PATTERN = Pattern.compile("^[A-Za-z0-9._:-]{1,128}$");
	private static final Pattern HEX_32_PATTERN = Pattern.compile("^[0-9a-fA-F]{32}$");
	private static final String ZERO_TRACE_ID = "00000000000000000000000000000000";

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
			String rawValue = request.getHeader(headerName);
			if (rawValue == null || rawValue.isBlank()) {
				continue;
			}
			String trimmed = rawValue.trim();
			if (HEADER_TRACEPARENT.equalsIgnoreCase(headerName)) {
				String traceId = extractW3cTraceId(trimmed);
				if (traceId != null) {
					return traceId;
				}
			} else if (SAFE_CORRELATION_ID_PATTERN.matcher(trimmed).matches()) {
				return trimmed;
			}
		}
		return null;
	}

	static String extractW3cTraceId(String traceparent) {
		if (traceparent == null || traceparent.isBlank()) {
			return null;
		}
		String[] parts = traceparent.split("-");
		if (parts.length != 4) {
			return null;
		}
		String traceId = parts[1];
		if (!HEX_32_PATTERN.matcher(traceId).matches() || ZERO_TRACE_ID.equals(traceId)) {
			return null;
		}
		return traceId.toLowerCase();
	}
}
