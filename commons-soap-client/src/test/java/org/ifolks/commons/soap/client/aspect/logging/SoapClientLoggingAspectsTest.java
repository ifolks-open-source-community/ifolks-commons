package org.ifolks.commons.soap.client.aspect.logging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.ifolks.commons.api.annotations.SensitiveData;
import org.ifolks.commons.log.aspects.annotations.ClientLoggingInterceptorPointcut;
import org.ifolks.commons.log.logger.AccessLogger;
import org.ifolks.commons.soap.client.annotations.SoapOneWayPublisher;
import org.ifolks.commons.soap.client.annotations.SoapTwoWaysConsumer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

class SoapClientLoggingAspectsTest {

	private ListAppender<ILoggingEvent> accessLogAppender;
	private SampleSoapGateway proxiedGateway;
	private Level previousLevel;

	record SoapOrderEvent(String orderId, @SensitiveData String customerToken) {
	}

	record SoapBookingReply(String confirmationCode, @SensitiveData String authPin) {
	}

	static class SampleSoapGateway {

		@SoapOneWayPublisher("ORDER_PUBLISHED_SOAP_JMS")
		public void publishOrderEvent(SoapOrderEvent event) {
			// Simulated SOAP-over-JMS one-way send
		}

		@SoapOneWayPublisher("ORDER_ROUTED_SOAP_JMS")
		public void publishRoutedEvent(String routingQueue, SoapOrderEvent event) {
			// Simulated multi-argument SOAP-over-JMS publish
		}

		@SoapOneWayPublisher("SILENT_EVENT")
		@ClientLoggingInterceptorPointcut(value = "CUSTOM_SILENT_EVENT", traceSentBody = false)
		public void publishSilentEvent(SoapOrderEvent event) {
			// Body omitted via pointcut override
		}

		@SoapTwoWaysConsumer("BOOKING_RESERVE_SOAP")
		public SoapBookingReply reserveBooking(String agencyCode, SoapOrderEvent request) {
			return new SoapBookingReply("CNF-" + agencyCode, "9999");
		}
	}

	@BeforeEach
	void setUp() {
		Logger accessLoggerSlf4j = (Logger) LoggerFactory.getLogger("ACCESS_LOG");
		previousLevel = accessLoggerSlf4j.getLevel();
		accessLoggerSlf4j.setLevel(Level.INFO);
		accessLogAppender = new ListAppender<>();
		accessLogAppender.start();
		accessLoggerSlf4j.addAppender(accessLogAppender);

		AccessLogger accessLogger = new AccessLogger();
		SoapOneWayPublisherLoggingAspect oneWayAspect = new SoapOneWayPublisherLoggingAspect(accessLogger);
		SoapTwoWaysConsumerLoggingAspect twoWaysAspect = new SoapTwoWaysConsumerLoggingAspect(accessLogger);
		twoWaysAspect.setTraceSentBody(true);
		twoWaysAspect.setTraceReceivedBody(true);

		AspectJProxyFactory factory = new AspectJProxyFactory(new SampleSoapGateway());
		factory.addAspect(oneWayAspect);
		factory.addAspect(twoWaysAspect);
		proxiedGateway = factory.getProxy();
	}

	@AfterEach
	void tearDown() {
		Logger accessLoggerSlf4j = (Logger) LoggerFactory.getLogger("ACCESS_LOG");
		accessLoggerSlf4j.detachAppender(accessLogAppender);
		accessLoggerSlf4j.setLevel(previousLevel);
	}

	@Test
	void shouldLogSoapOneWayPublisherOnJmsSoapChannelAndMaskSensitiveFields() {
		proxiedGateway.publishOrderEvent(new SoapOrderEvent("ORD-42", "secret-jwt"));

		assertEquals(1, accessLogAppender.list.size());
		String json = accessLogAppender.list.get(0).getFormattedMessage();
		assertTrue(json.contains("\"transactionStage\":\"INTERFACE_CALL\""));
		assertTrue(json.contains("\"interfaceName\":\"ORDER_PUBLISHED_SOAP_JMS\""));
		assertTrue(json.contains("\"interfaceChannel\":\"JMS_SOAP\""));
		assertTrue(json.contains("\"orderId\":\"ORD-42\""));
		assertTrue(json.contains("\"customerToken\":\"*****\""));
		assertFalse(json.contains("secret-jwt"));
	}

	@Test
	void shouldSerializeMultiArgumentSoapOneWayPublisherByParameterNames() {
		proxiedGateway.publishRoutedEvent("EU_EVENTS_QUEUE", new SoapOrderEvent("ORD-99", "secret-99"));

		assertEquals(1, accessLogAppender.list.size());
		String json = accessLogAppender.list.get(0).getFormattedMessage();
		assertTrue(json.contains("\"transactionStage\":\"INTERFACE_CALL\""));
		assertTrue(json.contains("\"interfaceName\":\"ORDER_ROUTED_SOAP_JMS\""));
		assertTrue(json.contains("\"interfaceChannel\":\"JMS_SOAP\""));
		assertTrue(json.contains("\"routingQueue\":\"EU_EVENTS_QUEUE\""));
		assertTrue(json.contains("\"event\":{\"orderId\":\"ORD-99\",\"customerToken\":\"*****\"}")
				|| (json.contains("\"event\":{") && json.contains("\"orderId\":\"ORD-99\"")));
		assertFalse(json.contains("secret-99"));
	}

	@Test
	void shouldHonorClientLoggingInterceptorPointcutOnSoapOneWayPublisher() {
		proxiedGateway.publishSilentEvent(new SoapOrderEvent("ORD-00", "secret-00"));

		assertEquals(1, accessLogAppender.list.size());
		String json = accessLogAppender.list.get(0).getFormattedMessage();
		assertTrue(json.contains("\"transactionStage\":\"INTERFACE_CALL\""));
		assertTrue(json.contains("\"interfaceName\":\"CUSTOM_SILENT_EVENT\""));
		assertTrue(json.contains("\"interfaceChannel\":\"JMS_SOAP\""));
		assertFalse(json.contains("ORD-00"));
		assertFalse(json.contains("secret-00"));
	}

	@Test
	void shouldSerializeMultiArgumentSoapTwoWaysConsumerByParameterNames() {
		SoapBookingReply reply = proxiedGateway.reserveBooking("FR01", new SoapOrderEvent("ORD-77", "secret-77"));
		assertEquals("CNF-FR01", reply.confirmationCode());
		assertEquals("9999", reply.authPin());

		assertEquals(2, accessLogAppender.list.size());
		String callJson = accessLogAppender.list.get(0).getFormattedMessage();
		assertTrue(callJson.contains("\"transactionStage\":\"INTERFACE_CALL\""));
		assertTrue(callJson.contains("\"interfaceName\":\"BOOKING_RESERVE_SOAP\""));
		assertTrue(callJson.contains("\"interfaceChannel\":\"HTTP_SOAP\""));
		assertTrue(callJson.contains("\"agencyCode\":\"FR01\""));
		assertTrue(callJson.contains("\"request\":{"));
		assertFalse(callJson.contains("secret-77"));

		String answerJson = accessLogAppender.list.get(1).getFormattedMessage();
		assertTrue(answerJson.contains("\"transactionStage\":\"INTERFACE_ANSWER\""));
		assertTrue(answerJson.contains("\"interfaceChannel\":\"HTTP_SOAP\""));
		assertTrue(answerJson.contains("\"confirmationCode\":\"CNF-FR01\""));
		assertTrue(answerJson.contains("\"authPin\":\"*****\""));
		assertFalse(answerJson.contains("9999"));
	}
}
