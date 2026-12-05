package org.ifolks.commons.rest.server.correlation;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.ifolks.commons.log.context.RequestChannels;
import org.ifolks.commons.log.context.RequestContext;
import org.ifolks.commons.log.context.RequestContextHolder;
import org.ifolks.commons.log.logger.AccessLogger;
import org.ifolks.commons.log.logger.ErrorLogger;
import org.ifolks.commons.rest.server.aspect.logging.RestLoggingAspect;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.RequestDispatcher;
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

	static class RecordingErrorLogger extends ErrorLogger {
		record ErrorEntry(Class<?> exType, String status, String label, String correlationId) {
		}

		final List<ErrorEntry> entries = new ArrayList<>();

		@Override
		public void logException(Exception e, String status, String label) {
			entries.add(new ErrorEntry(e.getClass(), status, label, MDC.get("correlationId")));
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
	public void testLogsCorrelatedAccessLogWithWwwAuthenticateReasonOn401AndFallbackOnAnonymous401() throws Exception {
		RecordingAccessLogger accessLogger = new RecordingAccessLogger();
		RestRequestContextFilter filter = new RestRequestContextFilter(accessLogger);

		// 1. Revoked / expired token with error & error_description in WWW-Authenticate
		MockHttpServletRequest revokedReq = new MockHttpServletRequest("GET", "/api/protected");
		revokedReq.addHeader("X-Correlation-Id", "corr-sec-revoked");
		MockHttpServletResponse revokedRes = new MockHttpServletResponse();

		filter.doFilter(revokedReq, revokedRes, (req, res) -> {
			HttpServletResponse httpRes = (HttpServletResponse) res;
			httpRes.setHeader("WWW-Authenticate",
					"Bearer error=\"invalid_token\", error_description=\"Session has been revoked\", resource_metadata=\"http://localhost/.well-known/oauth-protected-resource\"");
			httpRes.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
		});

		Assertions.assertEquals(1, accessLogger.requests.size());
		Assertions.assertEquals("GET /api/protected", accessLogger.requests.get(0).txType());
		Assertions.assertEquals("corr-sec-revoked", accessLogger.requests.get(0).correlationId());

		Assertions.assertEquals(1, accessLogger.responses.size());
		Assertions.assertEquals("401", accessLogger.responses.get(0).status());
		Assertions.assertEquals("invalid_token: Session has been revoked", accessLogger.responses.get(0).label());

		// 2. Anonymous request with only Bearer resource_metadata (no error attribute) -> falls back to "Unauthorized"
		MockHttpServletRequest anonReq = new MockHttpServletRequest("GET", "/api/protected");
		MockHttpServletResponse anonRes = new MockHttpServletResponse();
		filter.doFilter(anonReq, anonRes, (req, res) -> {
			HttpServletResponse httpRes = (HttpServletResponse) res;
			httpRes.setHeader("WWW-Authenticate",
					"Bearer resource_metadata=\"http://localhost/.well-known/oauth-protected-resource\"");
			httpRes.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
		});
		Assertions.assertEquals("Unauthorized", accessLogger.responses.get(1).label());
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
	public void testUncaughtFilterExceptionLogs500OnceAndErrorDispatchReusesSameIdsWithoutDuplicateLog() throws Exception {
		RecordingAccessLogger accessLogger = new RecordingAccessLogger();
		RecordingErrorLogger errorLogger = new RecordingErrorLogger();
		RestRequestContextFilter filter = new RestRequestContextFilter(accessLogger, errorLogger);

		// Pass 1: initial REQUEST dispatch (no incoming X-Correlation-Id) throws wrapped IllegalStateException
		MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/fail");
		MockHttpServletResponse response = new MockHttpServletResponse();
		AtomicReference<String> pass1TxId = new AtomicReference<>();

		Assertions.assertThrows(ServletException.class, () -> filter.doFilter(request, response, (req, res) -> {
			RequestContext ctx = RequestContextHolder.getContextOrNull();
			Assertions.assertNotNull(ctx);
			pass1TxId.set(ctx.getTransactionId());
			throw new ServletException("Filter wrapper", new IllegalStateException("SsoTokenValidator timeout"));
		}));

		String echoedCorrHeader = response.getHeader("X-Correlation-Id");
		Assertions.assertEquals(pass1TxId.get(), echoedCorrHeader);

		Assertions.assertEquals(1, accessLogger.requests.size());
		Assertions.assertEquals("POST /api/fail", accessLogger.requests.get(0).txType());
		Assertions.assertEquals(1, accessLogger.responses.size());
		Assertions.assertEquals("POST /api/fail", accessLogger.responses.get(0).txType());
		Assertions.assertEquals("500", accessLogger.responses.get(0).status());
		Assertions.assertEquals("SsoTokenValidator timeout", accessLogger.responses.get(0).label());
		Assertions.assertEquals(echoedCorrHeader, accessLogger.responses.get(0).correlationId());

		Assertions.assertEquals(1, errorLogger.entries.size());
		Assertions.assertEquals(IllegalStateException.class, errorLogger.entries.get(0).exType());
		Assertions.assertEquals("500", errorLogger.entries.get(0).status());
		Assertions.assertEquals("SsoTokenValidator timeout", errorLogger.entries.get(0).label());
		Assertions.assertEquals(echoedCorrHeader, errorLogger.entries.get(0).correlationId());

		// Pass 2: container ERROR dispatch to /error on the same request
		request.setDispatcherType(DispatcherType.ERROR);
		request.setRequestURI("/error");
		request.setAttribute(RequestDispatcher.ERROR_REQUEST_URI, "/api/fail");
		response.setStatus(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);

		AtomicReference<String> errorDispatchTxId = new AtomicReference<>();
		AtomicReference<String> errorDispatchMdcCorr = new AtomicReference<>();
		filter.doFilter(request, response, (req, res) -> {
			errorDispatchTxId.set(RequestContextHolder.getContextOrNull().getTransactionId());
			errorDispatchMdcCorr.set(MDC.get("correlationId"));
		});

		Assertions.assertEquals(pass1TxId.get(), errorDispatchTxId.get(),
				"ERROR dispatch must reuse the original transactionId");
		Assertions.assertEquals(echoedCorrHeader, errorDispatchMdcCorr.get(),
				"ERROR dispatch MDC correlationId must match the X-Correlation-Id response header");
		Assertions.assertEquals(1, accessLogger.requests.size(), "Must not emit duplicate GET /error REQUEST log");
		Assertions.assertEquals(1, accessLogger.responses.size(), "Must not emit duplicate GET /error 500 RESPONSE log");
		Assertions.assertEquals(1, errorLogger.entries.size(), "Must not emit duplicate ERROR_LOG entry");
		Assertions.assertNull(RequestContextHolder.getContextOrNull());
	}

	@Test
	public void testAsyncStartedSkipsPrematureLogAndLogsFinalStatusOnAsyncDispatch() throws Exception {
		RecordingAccessLogger accessLogger = new RecordingAccessLogger();
		RestRequestContextFilter filter = new RestRequestContextFilter(accessLogger);

		MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/stream");
		request.setAsyncSupported(true);
		MockHttpServletResponse response = new MockHttpServletResponse();

		// Pass 1: initial REQUEST starts async processing
		filter.doFilter(request, response, (req, res) -> {
			req.startAsync();
		});
		Assertions.assertTrue(accessLogger.responses.isEmpty(),
				"Must not log premature 200 OK while request.isAsyncStarted() is true");
		String echoedCorr = response.getHeader("X-Correlation-Id");
		Assertions.assertNotNull(echoedCorr);

		// Pass 2: ASYNC dispatch completes with 202 Accepted
		request.setAsyncStarted(false);
		request.setDispatcherType(DispatcherType.ASYNC);
		filter.doFilter(request, response, (req, res) -> {
			((HttpServletResponse) res).setStatus(HttpServletResponse.SC_ACCEPTED);
		});

		Assertions.assertEquals(1, accessLogger.requests.size());
		Assertions.assertEquals(1, accessLogger.responses.size());
		Assertions.assertEquals("202", accessLogger.responses.get(0).status());
		Assertions.assertEquals("Accepted", accessLogger.responses.get(0).label());
		Assertions.assertEquals(echoedCorr, accessLogger.responses.get(0).correlationId());
	}
}
