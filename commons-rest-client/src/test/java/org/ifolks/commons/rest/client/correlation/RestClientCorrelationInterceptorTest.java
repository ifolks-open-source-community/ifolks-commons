package org.ifolks.commons.rest.client.correlation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import org.ifolks.commons.log.context.CorrelationHeaders;
import org.ifolks.commons.log.context.RequestChannels;
import org.ifolks.commons.log.context.RequestContext;
import org.ifolks.commons.log.context.RequestContextHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class RestClientCorrelationInterceptorTest {

	@AfterEach
	void tearDown() {
		RequestContextHolder.unbind();
	}

	@Test
	void shouldInjectCorrelationIdFromRequestContextIntoRestClientRequests() {
		RestClient.Builder builder = RestClient.builder()
				.requestInterceptor(new RestClientCorrelationInterceptor());
		MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
		RestClient restClient = builder.build();

		RequestContextHolder.bind(new RequestContext("tx-1", "corr-abc-123", RequestChannels.HTTP_REST));

		server.expect(req -> assertEquals("https://partner.example.org/orders/1", req.getURI().toString()))
				.andExpect(req -> assertEquals("corr-abc-123",
						req.getHeaders().getFirst(CorrelationHeaders.HEADER_X_CORRELATION_ID)))
				.andRespond(withSuccess("{\"status\":\"ok\"}", MediaType.APPLICATION_JSON));

		String body = restClient.get()
				.uri("https://partner.example.org/orders/1")
				.retrieve()
				.body(String.class);

		assertEquals("{\"status\":\"ok\"}", body);
		server.verify();
	}

	@Test
	void shouldNotOverwriteExplicitlyProvidedCorrelationHeader() {
		RestClient.Builder builder = RestClient.builder()
				.requestInterceptor(new RestClientCorrelationInterceptor());
		MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
		RestClient restClient = builder.build();

		RequestContextHolder.bind(new RequestContext("tx-1", "corr-from-context", RequestChannels.HTTP_REST));

		server.expect(req -> assertEquals("https://partner.example.org/orders/2", req.getURI().toString()))
				.andExpect(req -> assertEquals("explicit-override-id",
						req.getHeaders().getFirst(CorrelationHeaders.HEADER_X_CORRELATION_ID)))
				.andRespond(withSuccess());

		restClient.get()
				.uri("https://partner.example.org/orders/2")
				.header(CorrelationHeaders.HEADER_X_CORRELATION_ID, "explicit-override-id")
				.retrieve()
				.toBodilessEntity();

		server.verify();
	}

	@Test
	void shouldOmitHeaderWhenNoContextIsBoundOrCorrelationIdIsUnsafe() {
		RestClient.Builder builder = RestClient.builder()
				.requestInterceptor(new RestClientCorrelationInterceptor("Correlation-Id"));
		MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
		RestClient restClient = builder.build();

		// 1. No RequestContext bound
		server.expect(req -> assertEquals("https://partner.example.org/ping", req.getURI().toString()))
				.andExpect(req -> assertNull(req.getHeaders().getFirst("Correlation-Id")))
				.andRespond(withSuccess());

		restClient.get().uri("https://partner.example.org/ping").retrieve().toBodilessEntity();
		server.verify();

		// 2. Unsafe / CRLF correlationId in context is rejected
		server.reset();
		RequestContextHolder.bind(new RequestContext("tx-2", "bad\r\nheader", RequestChannels.HTTP_REST));
		server.expect(req -> assertEquals("https://partner.example.org/ping", req.getURI().toString()))
				.andExpect(req -> assertNull(req.getHeaders().getFirst("Correlation-Id")))
				.andRespond(withSuccess());

		restClient.get().uri("https://partner.example.org/ping").retrieve().toBodilessEntity();
		server.verify();
	}

	@Test
	void shouldRejectNullOrBlankHeaderName() {
		assertThrows(NullPointerException.class, () -> new RestClientCorrelationInterceptor(null));
		assertThrows(IllegalArgumentException.class, () -> new RestClientCorrelationInterceptor("   "));
	}
}
