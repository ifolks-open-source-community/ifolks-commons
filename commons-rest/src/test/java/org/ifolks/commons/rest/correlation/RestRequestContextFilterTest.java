package org.ifolks.commons.rest.correlation;

import java.util.concurrent.atomic.AtomicReference;

import org.ifolks.commons.log.context.RequestChannels;
import org.ifolks.commons.log.context.RequestContext;
import org.ifolks.commons.log.context.RequestContextHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import jakarta.servlet.ServletException;

public class RestRequestContextFilterTest {

	@AfterEach
	public void tearDown() {
		RequestContextHolder.unbind();
	}

	@Test
	public void testBindsContextAndMdcThroughoutChainAndCleansUpAfterwards() throws Exception {
		RestRequestContextFilter filter = new RestRequestContextFilter();
		Assertions.assertEquals(Ordered.HIGHEST_PRECEDENCE, filter.getOrder());

		MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/items");
		request.addHeader("traceparent", "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01");
		MockHttpServletResponse response = new MockHttpServletResponse();

		AtomicReference<RequestContext> capturedContext = new AtomicReference<>();
		AtomicReference<String> capturedMdcCorrelation = new AtomicReference<>();

		filter.doFilter(request, response, (req, res) -> {
			capturedContext.set(RequestContextHolder.getContextOrNull());
			capturedMdcCorrelation.set(MDC.get("correlationId"));
		});

		Assertions.assertNotNull(capturedContext.get());
		Assertions.assertNotNull(capturedContext.get().getTransactionId());
		Assertions.assertEquals("4bf92f3577b34da6a3ce929d0e0e4736", capturedContext.get().getCorrelationId());
		Assertions.assertEquals(RequestChannels.HTTP_REST, capturedContext.get().getChannel());
		Assertions.assertEquals("4bf92f3577b34da6a3ce929d0e0e4736", capturedMdcCorrelation.get());
		Assertions.assertEquals("4bf92f3577b34da6a3ce929d0e0e4736", response.getHeader("X-Correlation-Id"));
		Assertions.assertNotNull(request.getAttribute(RestRequestContextFilter.START_TIME_ATTRIBUTE));

		// Cleaned up after chain completes
		Assertions.assertNull(RequestContextHolder.getContextOrNull());
		Assertions.assertNull(MDC.get("correlationId"));
		Assertions.assertNull(MDC.get("transactionId"));
	}

	@Test
	public void testFallbackToGeneratedTransactionIdAndCleanupOnFilterException() {
		RestRequestContextFilter filter = new RestRequestContextFilter();
		MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/fail");
		MockHttpServletResponse response = new MockHttpServletResponse();

		Assertions.assertThrows(ServletException.class, () -> filter.doFilter(request, response, (req, res) -> {
			RequestContext ctx = RequestContextHolder.getContextOrNull();
			Assertions.assertNotNull(ctx);
			Assertions.assertEquals(ctx.getTransactionId(), ctx.getCorrelationId());
			throw new ServletException("Filter failure");
		}));

		Assertions.assertNull(RequestContextHolder.getContextOrNull());
		Assertions.assertNull(MDC.get("correlationId"));
	}
}
