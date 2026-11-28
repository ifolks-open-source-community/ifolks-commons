package org.ifolks.commons.rest.aspect.correlation;

import java.util.List;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

public class RestCorrelationIdResolverTest {

	@Test
	public void testXCorrelationIdHasHighestPriority() {
		MockHttpServletRequest request = new MockHttpServletRequest();
		request.addHeader("X-Correlation-Id", "x-corr-123");
		request.addHeader("Correlation-Id", "legacy-456");
		request.addHeader("traceparent", "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01");

		Assertions.assertEquals("x-corr-123", RestCorrelationIdResolver.resolve(request));
	}

	@Test
	public void testLegacyCorrelationIdFallback() {
		MockHttpServletRequest request = new MockHttpServletRequest();
		request.addHeader("correlation-id", "  legacy-456  ");

		Assertions.assertEquals("legacy-456", RestCorrelationIdResolver.resolve(request));
	}

	@Test
	public void testW3cTraceparentFallback() {
		MockHttpServletRequest request = new MockHttpServletRequest();
		request.addHeader("traceparent", "00-4BF92F3577B34DA6A3CE929D0E0E4736-00f067aa0ba902b7-01");

		Assertions.assertEquals("4bf92f3577b34da6a3ce929d0e0e4736", RestCorrelationIdResolver.resolve(request));
	}

	@Test
	public void testInvalidOrZeroTraceparentIgnored() {
		MockHttpServletRequest zeroReq = new MockHttpServletRequest();
		zeroReq.addHeader("traceparent", "00-00000000000000000000000000000000-00f067aa0ba902b7-01");
		Assertions.assertNull(RestCorrelationIdResolver.resolve(zeroReq));

		MockHttpServletRequest malformedReq = new MockHttpServletRequest();
		malformedReq.addHeader("traceparent", "not-a-valid-traceparent");
		Assertions.assertNull(RestCorrelationIdResolver.resolve(malformedReq));
	}

	@Test
	public void testCustomHeadersList() {
		MockHttpServletRequest request = new MockHttpServletRequest();
		request.addHeader("Custom-Corr-Id", "custom-789");

		Assertions.assertEquals("custom-789",
				RestCorrelationIdResolver.resolve(request, List.of("Custom-Corr-Id", "X-Correlation-Id")));
	}
}
