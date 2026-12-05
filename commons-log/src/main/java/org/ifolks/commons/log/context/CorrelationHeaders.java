package org.ifolks.commons.log.context;

import java.util.List;
import java.util.regex.Pattern;

/**
 * Shared correlation header constants and safe validation helpers used across inbound and outbound adapters.
 *
 * @author Nicolas Thibault
 */
public final class CorrelationHeaders {

	public static final String HEADER_X_CORRELATION_ID = "X-Correlation-Id";
	public static final String HEADER_CORRELATION_ID = "Correlation-Id";
	public static final String HEADER_TRACEPARENT = "traceparent";

	public static final List<String> DEFAULT_HTTP_HEADERS = List.of(
			HEADER_X_CORRELATION_ID,
			HEADER_CORRELATION_ID,
			HEADER_TRACEPARENT);

	private static final Pattern SAFE_CORRELATION_ID_PATTERN = Pattern.compile("^[A-Za-z0-9._:-]{1,128}$");
	private static final Pattern HEX_32_PATTERN = Pattern.compile("^[0-9a-fA-F]{32}$");
	private static final String ZERO_TRACE_ID = "00000000000000000000000000000000";

	private CorrelationHeaders() {
	}

	public static boolean isValidCorrelationId(String value) {
		return value != null && SAFE_CORRELATION_ID_PATTERN.matcher(value).matches();
	}

	public static String extractW3cTraceId(String traceparent) {
		if (traceparent == null || traceparent.isBlank()) {
			return null;
		}
		String[] parts = traceparent.trim().split("-");
		if (parts.length != 4) {
			return null;
		}
		String traceId = parts[1];
		if (!HEX_32_PATTERN.matcher(traceId).matches() || ZERO_TRACE_ID.equals(traceId)) {
			return null;
		}
		return traceId.toLowerCase();
	}

	public static String sanitizeHeaderValue(String headerName, String rawValue) {
		if (headerName == null || headerName.isBlank() || rawValue == null || rawValue.isBlank()) {
			return null;
		}
		String trimmed = rawValue.trim();
		if (HEADER_TRACEPARENT.equalsIgnoreCase(headerName)) {
			return extractW3cTraceId(trimmed);
		}
		return isValidCorrelationId(trimmed) ? trimmed : null;
	}
}
