package org.ifolks.commons.rest.client.aspect.logging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;

import org.ifolks.commons.api.annotations.SensitiveData;
import org.ifolks.commons.api.exception.repository.ResourceNotFoundException;
import org.ifolks.commons.log.aspects.annotations.ClientLoggingInterceptorPointcut;
import org.ifolks.commons.log.logger.AccessLogger;
import org.ifolks.commons.rest.client.annotations.RestTwoWaysConsumer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

class RestTwoWaysConsumerLoggingAspectTest {

	private ListAppender<ILoggingEvent> accessLogAppender;
	private SamplePartnerRestClient proxiedClient;

	record PartnerPayload(String code, @SensitiveData String apiSecret) {
	}

	record PartnerResponse(String id, @SensitiveData String token) {
	}

	static class SamplePartnerRestClient {

		@RestTwoWaysConsumer("PARTNER_CREATE_ORDER")
		public ResponseEntity<PartnerResponse> createOrder(PartnerPayload payload) {
			return ResponseEntity.status(HttpStatus.CREATED).body(new PartnerResponse("ORD-1", "tok-secret"));
		}

		@RestTwoWaysConsumer("PARTNER_UPDATE_PNR")
		public PartnerResponse updatePnr(String pnrAddress, PartnerPayload payload, HttpHeaders customHeaders) {
			return new PartnerResponse(pnrAddress, "tok-2");
		}

		@RestTwoWaysConsumer("PARTNER_DELETE_PNR")
		@ClientLoggingInterceptorPointcut(value = "OVERRIDE_DELETE_PNR", traceSentBody = false, traceReceivedBody = false)
		public ResponseEntity<Void> deletePnr(String pnrAddress) {
			return ResponseEntity.noContent().build();
		}

		@RestTwoWaysConsumer("PARTNER_NOT_FOUND_HTTP2")
		public PartnerResponse failNotFoundHttp2(String id, HttpHeaders headers) {
			throw HttpClientErrorException.create(
					HttpStatus.NOT_FOUND,
					"",
					HttpHeaders.EMPTY,
					"<html><body>Sensitive internal partner stack or PII</body></html>".getBytes(StandardCharsets.UTF_8),
					StandardCharsets.UTF_8);
		}

		@RestTwoWaysConsumer("PARTNER_UNAVAILABLE")
		public PartnerResponse failServiceUnavailable() {
			throw HttpServerErrorException.create(
					HttpStatus.SERVICE_UNAVAILABLE,
					"Upstream Gateway Timeout",
					HttpHeaders.EMPTY,
					new byte[0],
					StandardCharsets.UTF_8);
		}

		@RestTwoWaysConsumer("PARTNER_DOMAIN_ERROR")
		public PartnerResponse failDomainException() {
			throw new ResourceNotFoundException("partner.account.not.found");
		}

		@RestTwoWaysConsumer("PARTNER_TIMEOUT")
		public PartnerResponse failNetworkTimeout() {
			throw new ResourceAccessException("Read timed out");
		}
	}

	@BeforeEach
	void setUp() {
		Logger accessLoggerSlf4j = (Logger) LoggerFactory.getLogger("ACCESS_LOG");
		accessLogAppender = new ListAppender<>();
		accessLogAppender.start();
		accessLoggerSlf4j.addAppender(accessLogAppender);

		RestTwoWaysConsumerLoggingAspect aspect = new RestTwoWaysConsumerLoggingAspect(new AccessLogger());
		aspect.setTraceSentBody(true);
		aspect.setTraceReceivedBody(true);

		AspectJProxyFactory factory = new AspectJProxyFactory(new SamplePartnerRestClient());
		factory.addAspect(aspect);
		proxiedClient = factory.getProxy();
	}

	@AfterEach
	void tearDown() {
		Logger accessLoggerSlf4j = (Logger) LoggerFactory.getLogger("ACCESS_LOG");
		accessLoggerSlf4j.detachAppender(accessLogAppender);
	}

	@Test
	void shouldUnwrapResponseEntityPreserve201StatusAndRedactSensitiveFields() {
		ResponseEntity<PartnerResponse> response = proxiedClient.createOrder(new PartnerPayload("A1", "my-secret"));
		assertEquals(HttpStatus.CREATED, response.getStatusCode());
		assertNotNull(response.getBody());
		assertEquals("tok-secret", response.getBody().token());

		assertEquals(2, accessLogAppender.list.size());
		String callJson = accessLogAppender.list.get(0).getFormattedMessage();
		String answerJson = accessLogAppender.list.get(1).getFormattedMessage();

		assertTrue(callJson.contains("\"transactionStage\":\"INTERFACE_CALL\""));
		assertTrue(callJson.contains("\"interfaceName\":\"PARTNER_CREATE_ORDER\""));
		assertTrue(callJson.contains("\"interfaceChannel\":\"HTTP_REST\""));
		assertTrue(callJson.contains("\"code\":\"A1\""));
		assertTrue(callJson.contains("\"apiSecret\":\"*****\""));
		assertFalse(callJson.contains("my-secret"));

		assertTrue(answerJson.contains("\"transactionStage\":\"INTERFACE_ANSWER\""));
		assertTrue(answerJson.contains("\"responseStatus\":\"201\""));
		assertTrue(answerJson.contains("\"responseLabel\":\"Created\""));
		assertTrue(answerJson.contains("\"id\":\"ORD-1\""));
		assertTrue(answerJson.contains("\"token\":\"*****\""));
		assertFalse(answerJson.contains("tok-secret"));
	}

	@Test
	void shouldSerializeMultiArgsAsNamedMapAndExcludeHttpHeaders() {
		HttpHeaders headers = new HttpHeaders();
		headers.set(HttpHeaders.AUTHORIZATION, "Bearer super-secret-jwt");

		proxiedClient.updatePnr("W5FJGI", new PartnerPayload("B2", "sec-2"), headers);

		assertEquals(2, accessLogAppender.list.size());
		String callJson = accessLogAppender.list.get(0).getFormattedMessage();
		String answerJson = accessLogAppender.list.get(1).getFormattedMessage();

		assertTrue(callJson.contains("\"pnrAddress\":\"W5FJGI\""));
		assertTrue(callJson.contains("\"payload\":{\"code\":\"B2\",\"apiSecret\":\"*****\"}"));
		assertFalse(callJson.contains("super-secret-jwt"));
		assertFalse(callJson.contains("customHeaders"));

		assertTrue(answerJson.contains("\"responseStatus\":\"200\""));
		assertTrue(answerJson.contains("\"responseLabel\":\"OK\""));
	}

	@Test
	void shouldHonorClientLoggingInterceptorPointcutOverridesAnd204NoContent() {
		proxiedClient.deletePnr("W5FJGI");

		assertEquals(2, accessLogAppender.list.size());
		String callJson = accessLogAppender.list.get(0).getFormattedMessage();
		String answerJson = accessLogAppender.list.get(1).getFormattedMessage();

		assertTrue(callJson.contains("\"interfaceName\":\"OVERRIDE_DELETE_PNR\""));
		assertFalse(callJson.contains("W5FJGI"));
		assertTrue(answerJson.contains("\"interfaceName\":\"OVERRIDE_DELETE_PNR\""));
		assertTrue(answerJson.contains("\"responseStatus\":\"204\""));
		assertTrue(answerJson.contains("\"responseLabel\":\"No Content\""));
	}

	@Test
	void shouldLogHttpStatusAndSafeReasonPhraseOnRestClientResponseExceptionWithoutLeakingBody() {
		HttpHeaders headers = new HttpHeaders();
		headers.set(HttpHeaders.AUTHORIZATION, "Bearer jwt-token");

		assertThrows(HttpClientErrorException.class, () -> proxiedClient.failNotFoundHttp2("ID-42", headers));

		assertEquals(2, accessLogAppender.list.size());
		String callJson = accessLogAppender.list.get(0).getFormattedMessage();
		String answerJson = accessLogAppender.list.get(1).getFormattedMessage();

		// Single non-HttpHeaders argument unwrapped directly
		assertTrue(callJson.contains("\"sentBody\":\"ID-42\""));
		assertFalse(callJson.contains("jwt-token"));

		// HTTP/2 empty statusText falls back to standard HttpStatus reason phrase, never raw HTML/PII body
		assertTrue(answerJson.contains("\"responseStatus\":\"404\""));
		assertTrue(answerJson.contains("\"responseLabel\":\"Not Found\""));
		assertFalse(answerJson.contains("Sensitive internal partner stack"));
	}

	@Test
	void shouldPreserveCustomStatusTextDomainExceptionsAndNetworkTimeouts() {
		assertThrows(HttpServerErrorException.class, () -> proxiedClient.failServiceUnavailable());
		String unavailableAnswer = accessLogAppender.list.get(1).getFormattedMessage();
		assertTrue(unavailableAnswer.contains("\"responseStatus\":\"503\""));
		assertTrue(unavailableAnswer.contains("\"responseLabel\":\"Upstream Gateway Timeout\""));

		accessLogAppender.list.clear();
		assertThrows(ResourceNotFoundException.class, () -> proxiedClient.failDomainException());
		String domainAnswer = accessLogAppender.list.get(1).getFormattedMessage();
		assertTrue(domainAnswer.contains("\"responseStatus\":\"404\""));
		assertTrue(domainAnswer.contains("\"responseLabel\":\"partner.account.not.found\""));

		accessLogAppender.list.clear();
		assertThrows(ResourceAccessException.class, () -> proxiedClient.failNetworkTimeout());
		String timeoutAnswer = accessLogAppender.list.get(1).getFormattedMessage();
		assertTrue(timeoutAnswer.contains("\"responseStatus\":\"500\""));
		assertTrue(timeoutAnswer.contains("\"responseLabel\":\"Read timed out\""));
	}
}
