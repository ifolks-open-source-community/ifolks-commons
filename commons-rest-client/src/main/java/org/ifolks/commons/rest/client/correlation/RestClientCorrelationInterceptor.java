package org.ifolks.commons.rest.client.correlation;

import java.io.IOException;
import java.util.Objects;

import org.ifolks.commons.log.context.CorrelationHeaders;
import org.ifolks.commons.log.context.RequestContext;
import org.ifolks.commons.log.context.RequestContextHolder;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;

/**
 * Outbound {@link ClientHttpRequestInterceptor} (compatible with both Spring {@code RestClient} and
 * {@code RestTemplate}) that propagates the current {@link RequestContext#getCorrelationId()} via an
 * HTTP header (defaulting to {@code X-Correlation-Id}) whenever not already present on the request.
 *
 * @author Nicolas Thibault
 */
public class RestClientCorrelationInterceptor implements ClientHttpRequestInterceptor {

	private final String correlationHeaderName;

	public RestClientCorrelationInterceptor() {
		this(CorrelationHeaders.HEADER_X_CORRELATION_ID);
	}

	public RestClientCorrelationInterceptor(String correlationHeaderName) {
		Objects.requireNonNull(correlationHeaderName, "correlationHeaderName must not be null");
		String trimmed = correlationHeaderName.trim();
		if (trimmed.isEmpty()) {
			throw new IllegalArgumentException("correlationHeaderName must not be blank");
		}
		this.correlationHeaderName = trimmed;
	}

	public String getCorrelationHeaderName() {
		return correlationHeaderName;
	}

	@Override
	public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
			throws IOException {
		RequestContext context = RequestContextHolder.getContextOrNull();
		if (context != null && CorrelationHeaders.isValidCorrelationId(context.getCorrelationId())
				&& request.getHeaders().getFirst(correlationHeaderName) == null) {
			request.getHeaders().set(correlationHeaderName, context.getCorrelationId());
		}
		return execution.execute(request, body);
	}
}
