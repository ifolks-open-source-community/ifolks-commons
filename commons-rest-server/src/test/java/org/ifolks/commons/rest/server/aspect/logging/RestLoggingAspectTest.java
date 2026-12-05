package org.ifolks.commons.rest.server.aspect.logging;

import java.util.ArrayList;
import java.util.List;

import org.ifolks.commons.log.aspects.annotations.LoggingAspectPointcut;
import org.ifolks.commons.log.logger.AccessLogger;
import org.ifolks.commons.rest.server.correlation.RestRequestContextFilter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

public class RestLoggingAspectTest {

	static class RecordingAccessLogger extends AccessLogger {
		record Entry(String txType, Object body, Long elapsedMillis, String status, String label) {
		}

		final List<Entry> requests = new ArrayList<>();
		final List<Entry> responses = new ArrayList<>();

		@Override
		public void logRequest(String transactionType, Object requestBody) {
			requests.add(new Entry(transactionType, requestBody, null, null, null));
		}

		@Override
		public void logResponse(String transactionType, Object responseBody, Long responseTimeMillis,
				String responseStatus, String responseLabel) {
			responses.add(new Entry(transactionType, responseBody, responseTimeMillis, responseStatus, responseLabel));
		}
	}

	static class SampleController {

		@PostMapping("/api/users")
		public ResponseEntity<String> createUser(@RequestBody String payload) {
			return ResponseEntity.status(HttpStatus.CREATED).body("created:" + payload);
		}

		@DeleteMapping("/api/users/1")
		@ResponseStatus(HttpStatus.NO_CONTENT)
		public void deleteUser() {
		}

		@GetMapping("/api/secret")
		@LoggingAspectPointcut(value = "FETCH_SECRET", traceRequestBody = false, traceResponseBody = false)
		public String fetchSecret() {
			return "top-secret";
		}

		@GetMapping("/api/boom")
		public String fail() {
			throw new IllegalStateException("controller failure");
		}
	}

	private RecordingAccessLogger accessLogger;
	private SampleController proxiedController;

	@BeforeEach
	public void setUp() {
		accessLogger = new RecordingAccessLogger();
		RestLoggingAspect aspect = new RestLoggingAspect(accessLogger);
		AspectJProxyFactory factory = new AspectJProxyFactory(new SampleController());
		factory.addAspect(aspect);
		proxiedController = factory.getProxy();
	}

	@AfterEach
	public void tearDown() {
		RequestContextHolder.resetRequestAttributes();
	}

	@Test
	public void testUnwrapsResponseEntityPreservesFilterStartTimeAndMarksResponseLogged() {
		MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/users");
		long initialFilterStart = System.currentTimeMillis() - 150L;
		request.setAttribute(RestRequestContextFilter.START_TIME_ATTRIBUTE, initialFilterStart);
		RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

		ResponseEntity<String> response = proxiedController.createUser("alice");

		Assertions.assertEquals(HttpStatus.CREATED, response.getStatusCode());
		Assertions.assertEquals(initialFilterStart, request.getAttribute(RestRequestContextFilter.START_TIME_ATTRIBUTE),
				"RestLoggingAspect must preserve START_TIME_ATTRIBUTE recorded by RestRequestContextFilter");
		Assertions.assertEquals(1, accessLogger.requests.size());
		Assertions.assertEquals("POST /api/users", accessLogger.requests.get(0).txType());
		Assertions.assertEquals("alice", accessLogger.requests.get(0).body());

		Assertions.assertEquals(1, accessLogger.responses.size());
		Assertions.assertTrue(accessLogger.responses.get(0).elapsedMillis() >= 150L,
				"Elapsed time must measure full end-to-end processing from filter entry");
		Assertions.assertEquals("201", accessLogger.responses.get(0).status());
		Assertions.assertEquals("Created", accessLogger.responses.get(0).label());
		Assertions.assertEquals("created:alice", accessLogger.responses.get(0).body());
		Assertions.assertEquals(Boolean.TRUE, request.getAttribute(RestLoggingAspect.REQUEST_LOGGED_ATTRIBUTE));
		Assertions.assertEquals(Boolean.TRUE, request.getAttribute(RestLoggingAspect.RESPONSE_LOGGED_ATTRIBUTE));
	}

	@Test
	public void testHonorsResponseStatusAnnotationAndPointcutOverrides() {
		MockHttpServletRequest deleteReq = new MockHttpServletRequest("DELETE", "/api/users/1");
		RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(deleteReq));
		proxiedController.deleteUser();

		Assertions.assertEquals("204", accessLogger.responses.get(0).status());
		Assertions.assertEquals("No Content", accessLogger.responses.get(0).label());

		MockHttpServletRequest secretReq = new MockHttpServletRequest("GET", "/api/secret");
		RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(secretReq));
		proxiedController.fetchSecret();

		Assertions.assertEquals("FETCH_SECRET", accessLogger.requests.get(1).txType());
		Assertions.assertEquals("FETCH_SECRET", accessLogger.responses.get(1).txType());
		Assertions.assertNull(accessLogger.responses.get(1).body());
	}

	@Test
	public void testPropagatesExceptionWithoutLoggingResponseSoDownstreamCanHandleIt() {
		MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/boom");
		RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

		Assertions.assertThrows(IllegalStateException.class, () -> proxiedController.fail());

		Assertions.assertEquals(1, accessLogger.requests.size());
		Assertions.assertTrue(accessLogger.responses.isEmpty(),
				"RestLoggingAspect must leave error response logging to RestExceptionHandler or RestRequestContextFilter");
		Assertions.assertEquals(Boolean.TRUE, request.getAttribute(RestLoggingAspect.REQUEST_LOGGED_ATTRIBUTE));
		Assertions.assertNull(request.getAttribute(RestLoggingAspect.RESPONSE_LOGGED_ATTRIBUTE));
		Assertions.assertEquals("GET /api/boom", request.getAttribute(RestLoggingAspect.TRANSACTION_TYPE_ATTRIBUTE));
	}
}
