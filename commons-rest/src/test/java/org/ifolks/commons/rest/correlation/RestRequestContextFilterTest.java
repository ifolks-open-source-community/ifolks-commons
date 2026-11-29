package org.ifolks.commons.rest.correlation;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.ifolks.commons.log.context.RequestChannels;
import org.ifolks.commons.log.context.RequestContext;
import org.ifolks.commons.log.context.RequestContextHolder;
import org.ifolks.commons.log.logger.AccessLogger;
import org.ifolks.commons.rest.aspect.logging.RestLoggingAspect;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletResponse;

public class RestRequestContextFilterTest {

	static class RecordingAccessLogger extends AccessLogger {
		record Entry(String txType, String status, String label, String correlationId) {
		}

		final List<Entry> requests = new ArrayList<>();
		final List<Entry> responses = new ArrayList<>();

		@Override
		public void logRequest(String transactionType, Object requestBody) {
			requests.add(new Entry(transactionType, null, null, MDC.get("correlationId")));
		}

		@Override
		public void logResponse(String transactionType, Object responseBody, Long responseTimeMillis,
				String responseStatus, String responseLabel) {
			responses.add(new Entry(transactionType, responseStatus, responseLabel, MDC.get("correlationId")));
		}
	}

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
	public void testLogsCorrelatedAccessLogWhenSecurityFilterShortCircuitsWith401() throws Exception {
		RecordingAccessLogger accessLogger = new RecordingAccessLogger();
		RestRequestContextFilter filter = new RestRequestContextFilter(accessLogger);

		MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/protected");
		request.addHeader("X-Correlation-Id", "corr-sec-401");
		MockHttpServletResponse response = new MockHttpServletResponse();

		filter.doFilter(request, response, (req, res) -> {
			HttpServletResponse httpRes = (HttpServletResponse) res;
			httpRes.setHeader("WWW-Authenticate", "Bearer error=\"invalid_token\"");
			httpRes.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
		});

		Assertions.assertEquals(1, accessLogger.requests.size());
		Assertions.assertEquals("GET /api/protected", accessLogger.requests.get(0).txType());
		Assertions.assertEquals("corr-sec-401", accessLogger.requests.get(0).correlationId());

		Assertions.assertEquals(1, accessLogger.responses.size());
		Assertions.assertEquals("GET /api/protected", accessLogger.responses.get(0).txType());
		Assertions.assertEquals("401", accessLogger.responses.get(0).status());
		Assertions.assertEquals("Unauthorized", accessLogger.responses.get(0).label());
		Assertions.assertEquals("corr-sec-401", accessLogger.responses.get(0).correlationId());
	}

	@Test
	public void testCompletesOnlyMissingResponseWhenRequestAlreadyLoggedByAspect() throws Exception {
		RecordingAccessLogger accessLogger = new RecordingAccessLogger();
		RestRequestContextFilter filter = new RestRequestContextFilter(accessLogger);

		MockHttpServletRequest request = new MockHttpServletRequest("POST", "/oauth2/token");
		request.addHeader("X-Correlation-Id", "corr-rfc6749");
		MockHttpServletResponse response = new MockHttpServletResponse();

		filter.doFilter(request, response, (req, res) -> {
			req.setAttribute(RestLoggingAspect.REQUEST_LOGGED_ATTRIBUTE, Boolean.TRUE);
			req.setAttribute(RestLoggingAspect.TRANSACTION_TYPE_ATTRIBUTE, "ISSUE_TOKEN");
			((HttpServletResponse) res).setStatus(HttpServletResponse.SC_BAD_REQUEST);
		});

		Assertions.assertTrue(accessLogger.requests.isEmpty(), "Must not re-log REQUEST when aspect already emitted it");
		Assertions.assertEquals(1, accessLogger.responses.size());
		Assertions.assertEquals("ISSUE_TOKEN", accessLogger.responses.get(0).txType());
		Assertions.assertEquals("400", accessLogger.responses.get(0).status());
		Assertions.assertEquals("Bad Request", accessLogger.responses.get(0).label());
		Assertions.assertEquals("corr-rfc6749", accessLogger.responses.get(0).correlationId());
	}

	@Test
	public void testFallbackToGeneratedTransactionIdAndNoBogusAccessLogOnUncaughtFilterException() {
		RecordingAccessLogger accessLogger = new RecordingAccessLogger();
		RestRequestContextFilter filter = new RestRequestContextFilter(accessLogger);
		MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/fail");
		MockHttpServletResponse response = new MockHttpServletResponse();

		Assertions.assertThrows(ServletException.class, () -> filter.doFilter(request, response, (req, res) -> {
			RequestContext ctx = RequestContextHolder.getContextOrNull();
			Assertions.assertNotNull(ctx);
			Assertions.assertEquals(ctx.getTransactionId(), ctx.getCorrelationId());
			throw new ServletException("Filter failure");
		}));

		Assertions.assertTrue(accessLogger.responses.isEmpty(),
				"Must not emit bogus 200 OK response log when an uncaught exception escapes the filter chain");
		Assertions.assertNull(RequestContextHolder.getContextOrNull());
		Assertions.assertNull(MDC.get("correlationId"));
	}
}
